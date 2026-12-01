package com.easyoa.security.application;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.easyoa.common.exception.ApiException;
import com.easyoa.common.exception.ErrorCode;
import com.easyoa.common.requestid.RequestContext;
import com.easyoa.securityevent.application.SecurityEventService;
import com.easyoa.securityevent.domain.SecurityEventType;

/** 独立事务保存 MFA 尝试，失败回滚不能抹去限流计数。 */
@Service
public class MfaAttemptService {
    private final JdbcTemplate jdbc;
    private final SecurityEventService events;
    public MfaAttemptService(JdbcTemplate jdbc, SecurityEventService events) { this.jdbc = jdbc; this.events = events; }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void attempt(Long userId, String operation) {
        String key = "mfa:" + userId;
        String ip = RequestContext.clientIp();
        // 相同账号的检查与记数串行；IP 桶先锁，再锁账号，保持一致顺序。
        if (ip != null) jdbc.queryForList("select pg_advisory_xact_lock(hashtextextended(?, 0))", "mfa-ip:" + ip);
        jdbc.queryForList("select pg_advisory_xact_lock(hashtextextended(?, 0))", key);
        Timestamp since = Timestamp.from(Instant.now().minusSeconds(600));
        Long userAttempts = jdbc.queryForObject("select count(*) from mfa_attempts where user_id=? and created_at>?", Long.class, userId, since);
        Long ipAttempts = ip == null ? 0L : jdbc.queryForObject("select count(*) from mfa_attempts where ip_address=? and created_at>?", Long.class, ip, since);
        if (userAttempts >= 10 || ipAttempts >= 50) throw new ApiException(ErrorCode.RATE_LIMITED);
        jdbc.update("insert into mfa_attempts(user_id,ip_address,operation) values (?,?,?)", userId, ip, operation);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(Long userId, String operation) {
        events.record(SecurityEventType.MFA_RECOVERY_FAILED, "WARNING", "MFA 验证或恢复失败",
                Map.of("userId", userId, "operation", operation));
    }

}
