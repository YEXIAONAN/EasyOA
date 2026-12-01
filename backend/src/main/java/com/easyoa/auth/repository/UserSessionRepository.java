package com.easyoa.auth.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.easyoa.auth.domain.UserSession;
import com.easyoa.user.domain.SystemRole;
import com.easyoa.user.domain.UserStatus;

public interface UserSessionRepository extends JpaRepository<UserSession, Long> {

    Optional<UserSession> findBySessionKeyHash(String sessionKeyHash);

    List<UserSession> findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastSeenAtDesc(Long userId, Instant now);

    /**
     * 会话有效性 + 用户 MFA 状态一次查询。
     *
     * <p>避免每个已登录请求先查会话、再查用户与安全设置；失效条件与
     * {@link UserSession#isActive()} 及用户启用状态保持一致。
     */
    interface SessionStateView {
        boolean getMfaSetupOnly();

        boolean getTotpEnabled();

        boolean getMfaRebindRequired();

        SystemRole getSystemRole();

        Instant getLastSeenAt();
    }

    @Query("""
            select s.mfaSetupOnly as mfaSetupOnly,
                   u.totpEnabled as totpEnabled,
                   u.mfaRebindRequired as mfaRebindRequired,
                   u.systemRole as systemRole,
                   s.lastSeenAt as lastSeenAt
            from UserSession s, User u
            where s.sessionKeyHash = :hash
              and s.userId = :userId
              and u.id = s.userId
              and s.revokedAt is null
              and s.expiresAt > :now
              and u.status = :activeStatus
            """)
    Optional<SessionStateView> findActiveState(@Param("hash") String hash, @Param("userId") Long userId,
            @Param("now") Instant now, @Param("activeStatus") UserStatus activeStatus);
}