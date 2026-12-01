package com.easyoa.security.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 128 位随机恢复码。只保存 SHA-256；所有操作由 MFA 服务先锁定用户行。 */
@Service
public class RecoveryCodeService {
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();
    public RecoveryCodeService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public List<String> generate(Long userId) {
        invalidate(userId);
        List<String> result = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            byte[] bytes = new byte[16];
            random.nextBytes(bytes);
            String raw = HexFormat.of().formatHex(bytes);
            String code = String.join("-", raw.substring(0, 8), raw.substring(8, 16), raw.substring(16, 24), raw.substring(24));
            jdbc.update("insert into mfa_recovery_codes(user_id,code_hash) values (?,?)", userId, hash(code));
            result.add(code);
        }
        return List.copyOf(result);
    }

    @Transactional
    public boolean consume(Long userId, String code) {
        if (code == null || !code.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{8}){3}")) return false;
        return jdbc.update("update mfa_recovery_codes set consumed_at=now() where user_id=? and code_hash=? and consumed_at is null and invalidated_at is null",
                userId, hash(code)) == 1;
    }

    @Transactional
    public void invalidate(Long userId) {
        jdbc.update("update mfa_recovery_codes set invalidated_at=now() where user_id=? and consumed_at is null and invalidated_at is null", userId);
    }

    @Transactional(readOnly = true)
    public long remaining(Long userId) {
        return jdbc.queryForObject("select count(*) from mfa_recovery_codes where user_id=? and consumed_at is null and invalidated_at is null", Long.class, userId);
    }

    private String hash(String code) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII))); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA-256 不可用"); }
    }
}
