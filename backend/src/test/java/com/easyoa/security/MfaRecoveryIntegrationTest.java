package com.easyoa.security;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.easyoa.AbstractIntegrationTest;
import com.easyoa.common.exception.ApiException;
import com.easyoa.security.application.MfaService;
import com.easyoa.security.domain.TotpAlgorithm;
import com.easyoa.user.domain.SystemRole;
import com.fasterxml.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MfaRecoveryIntegrationTest extends AbstractIntegrationTest {
    @Autowired TotpAlgorithm totp;
    @Autowired MfaService mfa;
    @Autowired PlatformTransactionManager transactionManager;
    private record Enrollment(String secret, List<String> codes) {}

    @Test void forcedAdminResetHasRestrictedRebindingPath() throws Exception {
        initializeSystemWithRoot("root");
        var root = login("root", DEFAULT_PASSWORD);
        var rootEnrollment = bind(root);
        var admin = createUser("admin", DEFAULT_PASSWORD, SystemRole.ADMIN);
        var old = login("admin", DEFAULT_PASSWORD);
        bind(old);
        forceAdminMfa();
        mockMvc.perform(post("/api/security/sensitive-operations/execute").session(root).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("type", "MFA_RESET", "targetId", admin.getId(),
                        "currentPassword", DEFAULT_PASSWORD, "totpCode", code(rootEnrollment.secret()), "reason", "管理员更换设备，需要重新绑定", "confirmation", "重置 MFA"))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/me").session(old)).andExpect(status().isUnauthorized());
        var loginResult = signIn("admin", DEFAULT_PASSWORD, null, null).andExpect(status().isOk()).andExpect(jsonPath("$.data.mfaSetupRequired").value(true)).andReturn();
        var restricted = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertRestricted(restricted);
        var replacement = bind(restricted);
        // 绑定完成也不把密码会话直接升级，必须重新通过新 MFA 登录。
        assertRestricted(restricted);
        signIn("admin", DEFAULT_PASSWORD, code(replacement.secret()), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.mfaSetupRequired").value(false));
        assertThat(jdbcTemplate.queryForObject("select count(*) from mfa_recovery_codes where user_id=? and invalidated_at is not null", Long.class, admin.getId())).isEqualTo(10);
    }

    @Test void recoveryCodeIsHashedConsumedOnceAndCannotBecomeBusinessSession() throws Exception {
        initializeSystemWithRoot("root");
        var user = createUser("member", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var session = login("member", DEFAULT_PASSWORD);
        var enrollment = bind(session);
        String recovery = enrollment.codes().getFirst();
        assertThat(enrollment.codes()).hasSize(10).doesNotHaveDuplicates();
        assertThat(jdbcTemplate.queryForList("select code_hash from mfa_recovery_codes where user_id=?", String.class, user.getId()))
                .allMatch(value -> value.matches("[a-f0-9]{64}")).doesNotContain(recovery);
        mockMvc.perform(get("/api/security/mfa").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recoveryCodesRemaining").value(10))
                .andExpect(jsonPath("$.data.recoveryCodes").doesNotExist()).andExpect(jsonPath("$.data.secret").doesNotExist());
        signIn("member", "Wrong-password-for-tests", null, recovery).andExpect(status().isUnauthorized());
        var result = signIn("member", DEFAULT_PASSWORD, null, recovery).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mfaSetupRequired").value(true)).andReturn();
        var restricted = (MockHttpSession) result.getRequest().getSession(false);
        mockMvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        assertRestricted(restricted);
        assertThat(jdbcTemplate.queryForObject("select count(*) from mfa_recovery_codes where user_id=? and consumed_at is not null", Long.class, user.getId())).isEqualTo(1);
        signIn("member", DEFAULT_PASSWORD, null, null).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("MFA_RECOVERY_REQUIRED"));
        signIn("member", DEFAULT_PASSWORD, null, recovery).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MFA_RECOVERY_INVALID"));
        var replacement = bind(restricted);
        signIn("member", DEFAULT_PASSWORD, code(replacement.secret()), null).andExpect(status().isOk());
        signIn("member", DEFAULT_PASSWORD, null, enrollment.codes().get(1)).andExpect(status().isUnprocessableEntity());
        assertThat(jdbcTemplate.queryForObject("select count(*) from security_events where event_type='MFA_RECOVERY' and detail->>'userId'=?", Long.class, user.getId().toString())).isEqualTo(1);
    }

    @Test void concurrentRecoveryCannotConsumeSameCodeTwice() throws Exception {
        initializeSystemWithRoot("root");
        var user = createUser("member", DEFAULT_PASSWORD, SystemRole.MEMBER);
        String recovery = bind(login("member", DEFAULT_PASSWORD)).codes().getFirst();
        var start = new CyclicBarrier(2);
        java.util.concurrent.Callable<String> recover = () -> {
            try {
                new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                    jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
                    try { start.await(15, TimeUnit.SECONDS); } catch (Exception ex) { throw new IllegalStateException(ex); }
                    mfa.recoverWithCode(user.getId(), recovery);
                });
                return "OK";
            } catch (ApiException ex) { return ex.errorCode().name(); }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(recover); var second = executor.submit(recover);
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS))).containsExactlyInAnyOrder("OK", "MFA_RECOVERY_INVALID");
        }
    }

    @Test void corruptedEnabledSecretNeverDowngradesAuthentication() throws Exception {
        initializeSystemWithRoot("root");
        var user = createUser("member", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var enrollment = bind(login("member", DEFAULT_PASSWORD));
        jdbcTemplate.update("update users set totp_secret_encrypted='v2:missing:broken' where id=?", user.getId());
        var response = signIn("member", DEFAULT_PASSWORD, code(enrollment.secret()), null)
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("TOTP_SECRET_UNAVAILABLE")).andReturn();
        assertThat(response.getRequest().getSession(false)).isNull();
        assertThat(userRepository.findById(user.getId()).orElseThrow().isTotpEnabled()).isTrue();
        // 有效恢复码是明确的恢复通道，不依赖损坏密文。
        signIn("member", DEFAULT_PASSWORD, null, enrollment.codes().getFirst()).andExpect(status().isOk()).andExpect(jsonPath("$.data.mfaSetupRequired").value(true));
    }

    @Test void failedEnrollmentAttemptsPersistAndAreRateLimited() throws Exception {
        initializeSystemWithRoot("root");
        var user = createUser("member", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var session = login("member", DEFAULT_PASSWORD);
        var start = mockMvc.perform(post("/api/security/mfa/enrollment").session(session).with(csrf())).andExpect(status().isOk()).andReturn();
        String secret = data(start).path("secret").asText();
        String bad = code(secret).equals("000000") ? "999999" : "000000";
        // 排除相邻 TOTP 时间窗碰巧同码的情况。
        while (totp.verify(secret, bad, Instant.now())) bad = String.format("%06d", (Integer.parseInt(bad)+1)%1000000);
        for (int i=0; i<9; i++) {
            mockMvc.perform(post("/api/security/mfa/enrollment/confirm").session(session).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("code", bad))))
                    .andExpect(status().isUnprocessableEntity());
        }
        mockMvc.perform(post("/api/security/mfa/enrollment/confirm").session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("code", code(secret)))))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        assertThat(jdbcTemplate.queryForObject("select count(*) from mfa_attempts where user_id=?", Long.class, user.getId())).isEqualTo(10);
        assertThat(jdbcTemplate.queryForObject("select count(*) from security_events where event_type='MFA_RECOVERY_FAILED' and detail->>'userId'=?", Long.class, user.getId().toString())).isEqualTo(9);
    }

    @Test void requiredPolicyAlsoRestrictsExistingUnboundAdminAndSessionExpires() throws Exception {
        initializeSystemWithRoot("root");
        createUser("admin", DEFAULT_PASSWORD, SystemRole.ADMIN);
        var session = login("admin", DEFAULT_PASSWORD);
        forceAdminMfa();
        assertRestricted(session);
        var result = signIn("admin", DEFAULT_PASSWORD, null, null).andExpect(status().isOk()).andReturn();
        var restricted = (MockHttpSession) result.getRequest().getSession(false);
        jdbcTemplate.update("update user_sessions set expires_at=now()-interval '1 second' where mfa_setup_only=true");
        mockMvc.perform(get("/api/security/mfa").session(restricted)).andExpect(status().isUnauthorized());
    }

    @Test void regeneratingCodesInvalidatesOldSetAndRequiresBothFactors() throws Exception {
        initializeSystemWithRoot("root");
        createUser("member", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var session = login("member", DEFAULT_PASSWORD);
        var first = bind(session);
        mockMvc.perform(post("/api/security/mfa/recovery-codes").session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("currentPassword", "wrong", "code", code(first.secret())))))
                .andExpect(status().isUnprocessableEntity());
        var result = mockMvc.perform(post("/api/security/mfa/recovery-codes").session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("currentPassword", DEFAULT_PASSWORD, "code", code(first.secret())))))
                .andExpect(status().isOk()).andReturn();
        assertThat(data(result).size()).isEqualTo(10);
        signIn("member", DEFAULT_PASSWORD, null, first.codes().getFirst()).andExpect(status().isUnprocessableEntity());
        forceAdminMfa();
    }

    private void forceAdminMfa() { systemSettingService.setValue("security.totp_required_for_admins", "true", null); }
    private void assertRestricted(MockHttpSession session) throws Exception {
        for (String path : List.of("/api/tasks/my", "/api/workspace/summary", "/api/projects", "/api/security/settings", "/api/notifications", "/api/files/1")) {
            mockMvc.perform(get(path).session(session)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("MFA_SETUP_REQUIRED"));
        }
        mockMvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.data.mfaSetupRequired").value(true));
        mockMvc.perform(post("/api/security/mfa/enrollment").session(session)).andExpect(status().isForbidden()); // CSRF 仍生效
    }
    private Enrollment bind(MockHttpSession session) throws Exception {
        var start = mockMvc.perform(post("/api/security/mfa/enrollment").session(session).with(csrf())).andExpect(status().isOk()).andReturn();
        String secret = data(start).path("secret").asText();
        var confirmed = mockMvc.perform(post("/api/security/mfa/enrollment/confirm").session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("code", code(secret)))))
                .andExpect(status().isOk()).andReturn();
        return new Enrollment(secret, objectMapper.convertValue(data(confirmed).path("recoveryCodes"), new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {}));
    }
    private org.springframework.test.web.servlet.ResultActions signIn(String username, String password, String code, String recovery) throws Exception {
        var body = new java.util.HashMap<String,Object>(); body.put("username", username); body.put("password", password);
        if (code != null) body.put("totpCode", code); if (recovery != null) body.put("recoveryCode", recovery);
        return mockMvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }
    private String code(String secret) { return totp.generateCode(secret, Instant.now()); }
    private JsonNode data(MvcResult response) throws Exception { return objectMapper.readTree(response.getResponse().getContentAsString()).path("data"); }
}
