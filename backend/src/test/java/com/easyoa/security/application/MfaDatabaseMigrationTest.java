package com.easyoa.security.application;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.*;

/** 在真实 V8 数据上升级，实际 pg_dump / pg_restore 后验证密钥与恢复状态。 */
class MfaDatabaseMigrationTest {
    @Test void upgradesV8AndRestoresMfaWithMatchingPrivateConfiguration() throws Exception {
        try (var pg = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("source_db")) {
            pg.start();
            var source = new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
            Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).target("8").load().migrate();
            var oldChecksums = source.queryForList("select checksum from flyway_schema_history where success order by installed_rank", Integer.class);
            String legacy = TotpCipherTest.legacy(TotpCipherTest.SECRET);
            source.update("insert into users(username,display_name,password_hash,totp_enabled,totp_secret_encrypted) values ('legacy','Legacy','synthetic-hash',true,?)", legacy);
            source.update("insert into user_sessions(user_id,session_key_hash,expires_at) select id,repeat('a',64),now()+interval '1 hour' from users");
            var latest = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).load();
            latest.migrate(); latest.validate();
            assertThat(source.queryForObject("select totp_secret_encrypted from users", String.class)).isEqualTo(legacy);
            assertThat(source.queryForObject("select mfa_rebind_required from users", Boolean.class)).isFalse();
            assertThat(source.queryForObject("select mfa_setup_only from user_sessions", Boolean.class)).isFalse();
            assertThat(source.queryForList("select checksum from flyway_schema_history where version::int <= 8 order by installed_rank", Integer.class)).isEqualTo(oldChecksums);
            var props = TotpCipherTest.properties(); props.getSecurity().setTotpLegacySessionSecret(TotpCipherTest.OLD_SESSION);
            var cipher = new TotpCipher(props);
            source.update("update users set totp_secret_encrypted=?", cipher.encrypt(cipher.decrypt(legacy)));
            source.update("insert into mfa_recovery_codes(user_id,code_hash) select id,repeat('b',64) from users");
            var dump = pg.execInContainer("pg_dump", "-U", pg.getUsername(), "-d", "source_db", "-Fc", "-f", "/tmp/mfa-backup.dump");
            assertThat(dump.getExitCode()).isZero();
            source.execute("create database recovered_db");
            var restore = pg.execInContainer("pg_restore", "-U", pg.getUsername(), "-d", "recovered_db", "--no-owner", "/tmp/mfa-backup.dump");
            assertThat(restore.getExitCode()).isZero();
            String restoredUrl = pg.getJdbcUrl().replace("source_db", "recovered_db");
            var recovered = new JdbcTemplate(new DriverManagerDataSource(restoredUrl, pg.getUsername(), pg.getPassword()));
            Flyway.configure().dataSource(restoredUrl, pg.getUsername(), pg.getPassword()).load().validate();
            String stored = recovered.queryForObject("select totp_secret_encrypted from users", String.class);
            props.getSecurity().setSessionSecret("rotated-session-key-after-restore-for-tests-only");
            assertThat(new TotpCipher(props).decrypt(stored)).isEqualTo(TotpCipherTest.SECRET);
            assertThat(recovered.queryForObject("select totp_enabled from users", Boolean.class)).isTrue();
            assertThat(recovered.queryForList("select code_hash from mfa_recovery_codes", String.class)).isEqualTo(List.of("b".repeat(64)));
            props.getSecurity().setTotpEncryptionKey(TotpCipherTest.OTHER_KEY);
            assertThatThrownBy(() -> new TotpCipher(props).decrypt(stored)).isInstanceOf(com.easyoa.common.exception.ApiException.class);
        }
    }
}
