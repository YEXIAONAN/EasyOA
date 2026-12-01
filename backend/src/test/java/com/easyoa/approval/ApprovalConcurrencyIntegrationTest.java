package com.easyoa.approval;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.easyoa.AbstractIntegrationTest;
import com.easyoa.approval.application.ApprovalService;
import com.easyoa.common.exception.ApiException;
import com.easyoa.common.security.SecurityUser;
import com.easyoa.user.domain.SystemRole;
import com.easyoa.user.domain.User;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApprovalConcurrencyIntegrationTest extends AbstractIntegrationTest {
    @Autowired ApprovalService service;
    @Autowired PlatformTransactionManager transactionManager;

    private record Fixture(Long id, long version, User first, User second, User applicant, User root) {}

    @Test
    void allLastTwoAdvanceExactlyOnce() throws Exception {
        var f = fixture("ALL");
        assertThat(race(f.first(), () -> service.approve(f.id(), "同意", f.version()),
                        f.second(), () -> service.approve(f.id(), "同意", f.version())))
                .containsExactlyInAnyOrder("OK", "OK");
        assertFinished(f.id(), "APPROVED", 2, 1);
    }

    @Test
    void anyOneOnlyOneDecisionWins() throws Exception {
        var f = fixture("ANY_ONE");
        assertThat(race(f.first(), () -> service.approve(f.id(), "同意", f.version()),
                        f.second(), () -> service.approve(f.id(), "同意", f.version())))
                .containsExactlyInAnyOrder("OK", "CONFLICT");
        assertFinished(f.id(), "APPROVED", 1, 1);
    }

    @Test
    void approveVersusRejectHasOneTerminalResult() throws Exception {
        var f = fixture("ANY_ONE");
        assertThat(race(f.first(), () -> service.approve(f.id(), "同意", f.version()),
                        f.second(), () -> service.reject(f.id(), "拒绝原因", f.version())))
                .containsExactlyInAnyOrder("OK", "CONFLICT");
        String state = jdbcTemplate.queryForObject("select status from approval_instances where id=?", String.class, f.id());
        assertThat(state).isIn("APPROVED", "REJECTED");
        assertFinished(f.id(), state, state.equals("APPROVED") ? 1 : 0, 1);
    }

    @Test
    void sameApproverRepeatedSubmissionIsStableConflict() throws Exception {
        var f = fixture("ALL");
        assertThat(race(f.first(), () -> service.approve(f.id(), "同意", f.version()),
                        f.first(), () -> service.approve(f.id(), "重复", f.version())))
                .containsExactlyInAnyOrder("OK", "CONFLICT");
        assertThat(jdbcTemplate.queryForObject("select status from approval_instances where id=?", String.class, f.id())).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject("select count(*) from approval_actions where instance_id=? and action='APPROVE'", Long.class, f.id())).isEqualTo(1);
    }

    @Test
    void repeatedCommandCannotApproveTheNextNodeForSamePerson() throws Exception {
        var f = fixture("ANY_ONE", true);
        assertThat(race(f.first(), () -> service.approve(f.id(), "同意", f.version()),
                f.first(), () -> service.approve(f.id(), "旧视图重复", f.version())))
                .containsExactlyInAnyOrder("OK", "CONFLICT");
        assertThat(jdbcTemplate.queryForObject("select status from approval_instances where id=?", String.class, f.id())).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject("select current_node_index from approval_instances where id=?", Integer.class, f.id())).isEqualTo(1);
        assertThat(race(f.second(), () -> service.approve(f.id(), "上一节点的过期请求", f.version()),
                f.first(), () -> service.approve(f.id(), "同一审批人的过期请求", f.version())))
                .containsExactly("CONFLICT", "CONFLICT");
        assertThat(jdbcTemplate.queryForObject("select count(*) from approval_actions where instance_id=? and action='APPROVE'", Long.class, f.id())).isEqualTo(1);
    }

    @Test
    void approveCompetesWithWithdrawAndReturnUnderSameLock() throws Exception {
        var f = fixture("ANY_ONE");
        assertThat(race(f.first(), () -> service.approve(f.id(), "同意", f.version()),
                f.applicant(), () -> service.withdraw(f.id(), f.version())))
                .containsExactlyInAnyOrder("OK", "CONFLICT");
        assertThat(jdbcTemplate.queryForObject("select status from approval_instances where id=?", String.class, f.id())).isIn("APPROVED", "CANCELLED");
    }

    @Test
    void approveVersusReturnHasOneWinner() throws Exception {
        var f = fixture("ANY_ONE");
        assertThat(race(f.first(), () -> service.approve(f.id(), "同意", f.version()),
                f.second(), () -> service.returnForRevision(f.id(), "补充资料", f.version())))
                .containsExactlyInAnyOrder("OK", "CONFLICT");
        assertThat(jdbcTemplate.queryForObject("select status from approval_instances where id=?", String.class, f.id())).isIn("APPROVED", "RETURNED");
    }

    @Test
    void approveVersusTransferDoesNotLoseOrDuplicateDecision() throws Exception {
        var f = fixture("ANY_ONE");
        var replacement = createUser("replacement", DEFAULT_PASSWORD, SystemRole.MEMBER);
        assertThat(race(f.first(), () -> service.approve(f.id(), "同意", f.version()),
                f.root(), () -> service.transfer(f.id(), new com.easyoa.approval.dto.TransferApprovalRequest(
                        f.first().getId(), replacement.getId(), "竞争转交", f.version()))))
                .containsExactlyInAnyOrder("OK", "CONFLICT");
        assertThat(jdbcTemplate.queryForObject("select count(*) from approval_actions where instance_id=? and action in ('APPROVE','TRANSFER')", Long.class, f.id())).isEqualTo(1);
    }

    private List<String> race(User first, Supplier<?> firstCommand, User second, Supplier<?> secondCommand) throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2, Thread.ofPlatform().name("approval-racer-", 0).factory())) {
            var one = executor.submit(command(first, firstCommand, start));
            var two = executor.submit(command(second, secondCommand, start));
            return List.of(one.get(40, TimeUnit.SECONDS), two.get(40, TimeUnit.SECONDS));
        }
    }

    private Callable<String> command(User user, Supplier<?> command, CyclicBarrier start) {
        return () -> {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    new SecurityUser(user.getId(), user.getUsername(), user.getDisplayName(), user.getSystemRole(), false, true, user.getPasswordHash()),
                    null, List.of()));
            try {
                var tx = new TransactionTemplate(transactionManager);
                tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                return tx.execute(status -> {
                    jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
                    try { start.await(20, TimeUnit.SECONDS); } catch (Exception ex) { throw new IllegalStateException(ex); }
                    command.get();
                    return "OK";
                });
            } catch (ApiException ex) {
                return ex.errorCode().name();
            } finally { SecurityContextHolder.clearContext(); }
        };
    }

    private void assertFinished(Long id, String state, int approves, int terminalNotifications) {
        assertThat(jdbcTemplate.queryForObject("select status from approval_instances where id=?", String.class, id)).isEqualTo(state);
        assertThat(jdbcTemplate.queryForObject("select count(*) from approval_actions where instance_id=? and action='APPROVE'", Long.class, id)).isEqualTo(approves);
        assertThat(jdbcTemplate.queryForObject("select count(*) from notifications where resource_type='APPROVAL' and resource_id=? and type in ('APPROVAL_APPROVED','APPROVAL_REJECTED')", Long.class, id)).isEqualTo(terminalNotifications);
        assertThat(jdbcTemplate.queryForObject("select count(*) from audit_logs where resource_type='APPROVAL' and resource_id=? and action in ('APPROVAL_APPROVED','APPROVAL_REJECTED')", Long.class, id.toString())).isEqualTo(1);
    }

    private Fixture fixture(String mode) throws Exception {
        return fixture(mode, false);
    }

    private Fixture fixture(String mode, boolean repeatNode) throws Exception {
        var root = initializeSystemWithRoot("root");
        var rootSession = login("root", DEFAULT_PASSWORD);
        var applicant = createUser("applicant", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var first = createUser("first", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var second = createUser("second", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var nodes = new java.util.ArrayList<Map<String, Object>>();
        nodes.add(Map.of("name", "审批", "mode", mode, "approvers", List.of(
                Map.of("type", "FIXED_USER", "userId", first.getId()), Map.of("type", "FIXED_USER", "userId", second.getId()))));
        if (repeatNode) nodes.add(Map.of("name", "再次审批", "mode", mode, "approvers", List.of(Map.of("type", "FIXED_USER", "userId", first.getId()))));
        Long template = id(rootSession, "/api/approval-templates", Map.of("name", "并发测试", "formFields", List.of(Map.of("key", "reason", "label", "原因", "type", "TEXT", "required", false)), "nodes", nodes));
        var session = login(applicant.getUsername(), DEFAULT_PASSWORD);
        Long instance = id(session, "/api/approvals", Map.of("templateId", template, "title", "并发申请", "values", Map.of()));
        mockMvc.perform(post("/api/approvals/{id}/submit", instance).session(session).with(csrf())).andExpect(status().isOk());
        return new Fixture(instance, jdbcTemplate.queryForObject("select version from approval_instances where id=?", Long.class, instance), first, second, applicant, root);
    }

    private Long id(MockHttpSession session, String path, Object body) throws Exception {
        var result = mockMvc.perform(post(path).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data").path("id").asLong();
    }
}
