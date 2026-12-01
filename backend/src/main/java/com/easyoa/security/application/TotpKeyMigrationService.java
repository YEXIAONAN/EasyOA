package com.easyoa.security.application;

import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.easyoa.audit.application.AuditEntry;
import com.easyoa.audit.application.AuditService;
import com.easyoa.audit.domain.RiskLevel;
import com.easyoa.securityevent.application.SecurityEventService;
import com.easyoa.securityevent.domain.SecurityEventType;

/** 显式、全有或全无的重加密；包含待确认与已软删除账号，历史 Secret 不会被漏过。 */
@Service
public class TotpKeyMigrationService {
    private final JdbcTemplate jdbc;
    private final TotpCipher cipher;
    private final AuditService audit;
    private final SecurityEventService events;
    public TotpKeyMigrationService(JdbcTemplate jdbc, TotpCipher cipher, AuditService audit, SecurityEventService events) {
        this.jdbc = jdbc; this.cipher = cipher; this.audit = audit; this.events = events;
    }

    @Transactional
    public int migrate() {
        int changed = 0;
        var rows = jdbc.queryForList("select id,totp_secret_encrypted from users where totp_secret_encrypted is not null or totp_enabled order by id for update");
        for (var row : rows) {
            String stored = (String) row.get("totp_secret_encrypted");
            String secret = cipher.decrypt(stored); // 即便版本已是 active 也校验 GCM，错误则整批回滚。
            if (!cipher.usesActiveKey(stored)) {
                jdbc.update("update users set totp_secret_encrypted=?,version=version+1,updated_at=now() where id=?", cipher.encrypt(secret), row.get("id"));
                changed++;
            }
        }
        audit.record(AuditEntry.action("SECURITY_TOTP_KEY_MIGRATED", RiskLevel.CRITICAL).after(Map.of("changed", changed)).reason("显式启动 TOTP 密钥迁移"));
        events.record(SecurityEventType.TOTP_KEY_MIGRATED, "INFO", "TOTP 密文迁移完成", Map.of("changed", changed));
        return changed;
    }
}
