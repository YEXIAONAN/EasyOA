package com.easyoa.auth.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.easyoa.auth.domain.UserSession;
import com.easyoa.auth.dto.SessionSummaryResponse;
import com.easyoa.auth.repository.UserSessionRepository;
import com.easyoa.common.config.EasyOaProperties;
import com.easyoa.common.requestid.RequestContext;
import com.easyoa.common.util.HmacUtils;
import com.easyoa.user.domain.SystemRole;
import com.easyoa.user.domain.UserStatus;

/**
 * 会话管理：注册、校验、撤销。
 *
 * <p>数据库只保存 {@code HMAC-SHA256(会话密钥, sessionId)}，即使数据库泄露也无法伪造会话。
 */
@Service
public class SessionService {

    /** lastSeenAt 写入节流：避免每个请求都产生一次更新。 */
    private static final Duration TOUCH_INTERVAL = Duration.ofSeconds(60);

    private final UserSessionRepository userSessionRepository;
    private final EasyOaProperties properties;

    public SessionService(UserSessionRepository userSessionRepository, EasyOaProperties properties) {
        this.userSessionRepository = userSessionRepository;
        this.properties = properties;
    }

    /** 登录成功后登记会话。 */
    @Transactional
    public void register(String sessionId, Long userId) {
        register(sessionId, userId, false);
    }

    @Transactional
    public void register(String sessionId, Long userId, boolean mfaSetupOnly) {
        Instant now = Instant.now();
        UserSession session = new UserSession(
                userId,
                hash(sessionId),
                RequestContext.clientIp(),
                RequestContext.userAgent(),
                now.plus(mfaSetupOnly ? Duration.ofMinutes(10) : properties.getSecurity().getSessionTimeout()));
        if (mfaSetupOnly) session.restrictToMfaSetup();
        userSessionRepository.save(session);
    }

    @Transactional(readOnly = true)
    public boolean isMfaSetupOnly(String sessionId) {
        return userSessionRepository.findBySessionKeyHash(hash(sessionId))
                .map(UserSession::isMfaSetupOnly).orElse(true);
    }

    /**
     * 会话校验结果：一次查询同时返回有效性与 MFA 所需状态。
     */
    public record SessionValidation(boolean valid, boolean mfaSetupOnly, boolean totpEnabled,
            boolean mfaRebindRequired, SystemRole systemRole) {

        public static SessionValidation invalid() {
            return new SessionValidation(false, false, false, false, null);
        }
    }

    /**
     * 校验会话是否仍然有效（未被撤销、未过期、属于该用户），并在节流窗口外刷新活跃时间。
     *
     * <p>会话与用户的 MFA 状态通过一次联表查询返回，避免每个已登录请求重复查询会话与用户。
     */
    @Transactional
    public SessionValidation validateAndTouch(String sessionId, Long userId) {
        Instant now = Instant.now();
        String hash = hash(sessionId);
        var state = userSessionRepository.findActiveState(hash, userId, now, UserStatus.ACTIVE);
        if (state.isEmpty()) {
            return SessionValidation.invalid();
        }
        UserSessionRepository.SessionStateView session = state.get();
        if (session.getLastSeenAt().isBefore(now.minus(TOUCH_INTERVAL))) {
            userSessionRepository.findBySessionKeyHash(hash)
                    .ifPresent(entity -> entity.touch(now, now.plus(properties.getSecurity().getSessionTimeout())));
        }
        return new SessionValidation(true, session.getMfaSetupOnly(), session.getTotpEnabled(),
                session.getMfaRebindRequired(), session.getSystemRole());
    }

    @Transactional
    public void revoke(String sessionId, String reason) {
        userSessionRepository.findBySessionKeyHash(hash(sessionId)).ifPresent(session -> session.revoke(reason));
    }

    @Transactional
    public void revokeById(Long sessionId, Long userId, String reason) {
        userSessionRepository.findById(sessionId)
                .filter(session -> session.getUserId().equals(userId))
                .ifPresent(session -> session.revoke(reason));
    }

    /**
     * 撤销某用户的全部会话（可保留当前会话，例如修改密码后强制其他设备下线）。
     *
     * @return 被撤销的会话数量
     */
    @Transactional
    public int revokeAllForUser(Long userId, String reason, String keepSessionId) {
        String keepHash = keepSessionId == null ? null : hash(keepSessionId);
        List<UserSession> sessions = userSessionRepository
                .findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastSeenAtDesc(userId, Instant.now());
        int revoked = 0;
        for (UserSession session : sessions) {
            if (keepHash != null && keepHash.equals(session.getSessionKeyHash())) {
                continue;
            }
            session.revoke(reason);
            revoked++;
        }
        return revoked;
    }

    @Transactional(readOnly = true)
    public List<SessionSummaryResponse> listActiveSessions(Long userId, String currentSessionId) {
        String currentHash = currentSessionId == null ? null : hash(currentSessionId);
        return userSessionRepository
                .findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastSeenAtDesc(userId, Instant.now())
                .stream()
                .map(session -> SessionSummaryResponse.from(session, currentHash))
                .toList();
    }

    private String hash(String sessionId) {
        return HmacUtils.hmacSha256Hex(properties.getSecurity().getSessionSecret(), sessionId);
    }
}
