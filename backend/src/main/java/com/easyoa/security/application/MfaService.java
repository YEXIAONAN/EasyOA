package com.easyoa.security.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.easyoa.audit.application.AuditEntry;
import com.easyoa.audit.application.AuditService;
import com.easyoa.audit.domain.RiskLevel;
import com.easyoa.auth.application.SessionService;
import com.easyoa.common.audit.AuditActions;
import com.easyoa.common.exception.ApiException;
import com.easyoa.common.exception.ErrorCode;
import com.easyoa.security.domain.TotpAlgorithm;
import com.easyoa.security.dto.MfaConfirmationView;
import com.easyoa.security.dto.MfaEnrollmentView;
import com.easyoa.security.dto.MfaStatusView;
import com.easyoa.securityevent.application.SecurityEventService;
import com.easyoa.securityevent.domain.SecurityEventType;
import com.easyoa.user.domain.SystemRole;
import com.easyoa.user.domain.User;
import com.easyoa.user.repository.UserRepository;

/** MFA 生命周期均按 用户 → 恢复码 → 会话 的顺序锁定/修改。 */
@Service
public class MfaService {
    private static final String ISSUER = "EasyOA";
    private final UserRepository users;
    private final TotpAlgorithm totp;
    private final TotpCipher cipher;
    private final SecuritySettingsService settings;
    private final PasswordEncoder passwords;
    private final SessionService sessions;
    private final AuditService audit;
    private final SecurityEventService events;
    private final RecoveryCodeService recoveryCodes;
    private final MfaAttemptService attempts;

    public MfaService(UserRepository users, TotpAlgorithm totp, TotpCipher cipher,
            SecuritySettingsService settings, PasswordEncoder passwords, SessionService sessions,
            AuditService audit, SecurityEventService events, RecoveryCodeService recoveryCodes, MfaAttemptService attempts) {
        this.users = users; this.totp = totp; this.cipher = cipher; this.settings = settings;
        this.passwords = passwords; this.sessions = sessions; this.audit = audit; this.events = events;
        this.recoveryCodes = recoveryCodes; this.attempts = attempts;
    }

    @Transactional(readOnly = true)
    public MfaStatusView status(Long userId) {
        User user = load(userId);
        return new MfaStatusView(user.isTotpEnabled(), !user.isTotpEnabled() && user.getTotpSecretEncrypted() != null,
                settings.totpRequiredForAdmins(), requiresSetup(user), recoveryCodes.remaining(userId));
    }

    @Transactional(readOnly = true)
    public boolean requiresSetup(Long userId) { return requiresSetup(load(userId)); }

    /**
     * 基于会话校验结果判断是否需要强制绑定，避免每请求重复加载用户。
     */
    @Transactional(readOnly = true)
    public boolean requiresSetup(boolean totpEnabled, boolean mfaRebindRequired, SystemRole systemRole) {
        return !totpEnabled && (mfaRebindRequired
                || (systemRole != null && systemRole.isAdminLike() && settings.totpRequiredForAdmins()));
    }

    @Transactional(readOnly = true)
    public boolean requiresRecoveryCode(Long userId) { return load(userId).isMfaRecoveryPending(); }

    private boolean requiresSetup(User user) {
        return requiresSetup(user.isTotpEnabled(), user.isMfaRebindRequired(), user.getSystemRole());
    }

    @Transactional
    public MfaEnrollmentView startEnrollment(Long userId) {
        attempts.attempt(userId, "MFA_ENROLL_START");
        User user = lock(userId);
        if (user.isTotpEnabled()) throw new ApiException(ErrorCode.TOTP_ALREADY_ENABLED);
        String secret = totp.generateSecret();
        user.stageTotpSecret(cipher.encrypt(secret));
        return new MfaEnrollmentView(ISSUER, user.getUsername(), secret, totp.otpauthUri(ISSUER, user.getUsername(), secret));
    }

    @Transactional
    public MfaConfirmationView confirmEnrollment(Long userId, String code) {
        attempts.attempt(userId, "MFA_ENROLL_CONFIRM");
        User user = lock(userId);
        if (user.isTotpEnabled()) throw new ApiException(ErrorCode.TOTP_ALREADY_ENABLED);
        if (user.getTotpSecretEncrypted() == null) throw new ApiException(ErrorCode.TOTP_NOT_ENABLED, "绑定已失效，请重新获取绑定密钥");
        verifySecret(user, code, "ENROLL_CONFIRM");
        user.enableTotp();
        List<String> codes = recoveryCodes.generate(userId);
        audit.record(AuditEntry.action(AuditActions.SECURITY_TOTP_BOUND, RiskLevel.ELEVATED).resource("USER", userId).reason("绑定动态口令"));
        recordCodesGenerated(userId);
        return new MfaConfirmationView(true, codes);
    }

    @Transactional
    public void cancelEnrollment(Long userId) {
        User user = lock(userId);
        if (user.isTotpEnabled()) throw new ApiException(ErrorCode.TOTP_ALREADY_ENABLED);
        // clearTotp 不清除 rebind 标记，取消向导不能解除恢复限制。
        user.clearTotp();
    }

    @Transactional
    public MfaStatusView disable(Long userId, String password, String code) {
        attempts.attempt(userId, "MFA_DISABLE");
        User user = lock(userId);
        if (!user.isTotpEnabled()) throw new ApiException(ErrorCode.TOTP_NOT_ENABLED);
        if (settings.totpRequiredForAdmins() && user.getSystemRole().isAdminLike()) {
            throw ApiException.forbidden("当前策略要求管理员启用动态口令，请通过 ROOT 恢复流程重新绑定");
        }
        verifyPassword(user, password, "DISABLE");
        verifySecret(user, code, "DISABLE");
        user.clearTotp();
        recoveryCodes.invalidate(userId);
        audit.record(AuditEntry.action(AuditActions.SECURITY_TOTP_RESET, RiskLevel.ELEVATED).resource("USER", userId).reason("用户自助解绑动态口令"));
        events.record(SecurityEventType.MFA_RESET, "WARNING", "用户自助解绑动态口令", Map.of("userId", userId, "selfService", true));
        return status(userId);
    }

    @Transactional
    public boolean verifyCode(Long userId, String code) {
        attempts.attempt(userId, "MFA_VERIFY");
        User user = load(userId);
        if (!user.isTotpEnabled()) return false;
        return totp.verify(cipher.decrypt(user.getTotpSecretEncrypted()), code, Instant.now());
    }

    @Transactional
    public List<String> regenerateRecoveryCodes(Long userId, String password, String code) {
        attempts.attempt(userId, "MFA_RECOVERY_CODES");
        User user = lock(userId);
        if (!user.isTotpEnabled()) throw new ApiException(ErrorCode.TOTP_NOT_ENABLED);
        verifyPassword(user, password, "RECOVERY_CODES");
        verifySecret(user, code, "RECOVERY_CODES");
        List<String> codes = recoveryCodes.generate(userId);
        recordCodesGenerated(userId);
        return codes;
    }

    /** 仅在密码校验成功后由 AuthService 调用。有效恢复码不会直接授予业务会话。 */
    @Transactional
    public void recoverWithCode(Long userId, String code) {
        attempts.attempt(userId, "MFA_RECOVER");
        User user = lock(userId);
        if ((!user.isTotpEnabled() && !user.isMfaRecoveryPending()) || !recoveryCodes.consume(userId, code)) {
            attempts.failed(userId, "RECOVERY_CODE");
            throw new ApiException(ErrorCode.MFA_RECOVERY_INVALID);
        }
        user.requireMfaRecovery();
        // 其余码保留到确认绑定时作废：受限会话过期后仍可用另一枚码继续恢复。
        int revoked = sessions.revokeAllForUser(userId, "MFA_RECOVERY", null);
        audit.record(AuditEntry.action("SECURITY_MFA_RECOVERED", RiskLevel.CRITICAL).resource("USER", userId).after(Map.of("revokedSessions", revoked)).reason("一次性恢复码恢复，仅允许重新绑定"));
        events.record(SecurityEventType.MFA_RECOVERY, "WARNING", "恢复码已消费，等待重新绑定", Map.of("userId", userId, "revokedSessions", revoked));
    }

    /** ROOT 高危通道已验证操作者；重置后所有角色都必须通过受限会话重新绑定。 */
    @Transactional
    public Map<String, Object> resetByRoot(Long targetUserId, String reason) {
        User user = lock(targetUserId);
        boolean enabled = user.isTotpEnabled();
        user.requireMfaRebind();
        recoveryCodes.invalidate(targetUserId);
        int revoked = sessions.revokeAllForUser(targetUserId, "MFA_RESET", null);
        audit.record(AuditEntry.action(AuditActions.SECURITY_TOTP_RESET, RiskLevel.CRITICAL).resource("USER", targetUserId)
                .before(Map.of("totpEnabled", enabled, "username", user.getUsername()))
                .after(Map.of("totpEnabled", false, "rebindRequired", true, "revokedSessions", revoked)).reason(reason));
        return Map.of("username", user.getUsername(), "wasEnabled", enabled, "revokedSessions", revoked);
    }

    private void verifyPassword(User user, String password, String operation) {
        if (!passwords.matches(password, user.getPasswordHash())) {
            attempts.failed(user.getId(), operation);
            throw new ApiException(ErrorCode.PASSWORD_MISMATCH);
        }
    }
    private void verifySecret(User user, String code, String operation) {
        if (!totp.verify(cipher.decrypt(user.getTotpSecretEncrypted()), code, Instant.now())) {
            attempts.failed(user.getId(), operation);
            throw new ApiException(ErrorCode.TOTP_INVALID);
        }
    }
    private void recordCodesGenerated(Long userId) {
        events.record(SecurityEventType.MFA_RECOVERY_CODES_GENERATED, "INFO", "已生成新恢复码，旧恢复码已作废", Map.of("userId", userId, "count", 10));
    }
    private User load(Long userId) { return users.findById(userId).orElseThrow(ApiException::notFound); }
    private User lock(Long userId) { return users.findByIdForUpdate(userId).orElseThrow(ApiException::notFound); }
}
