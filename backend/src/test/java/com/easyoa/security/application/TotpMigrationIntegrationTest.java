package com.easyoa.security.application;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.easyoa.AbstractIntegrationTest;
import com.easyoa.user.domain.SystemRole;
import static org.assertj.core.api.Assertions.*;

@TestPropertySource(properties = "easyoa.security.totp-legacy-session-secret=synthetic-old-session-secret-for-migration-only-2026")
class TotpMigrationIntegrationTest extends AbstractIntegrationTest {
    @Autowired TotpKeyMigrationService migration;
    @Autowired TotpCipher cipher;

    @Test void migratesEnabledStagedAndDeletedSecretsWithoutLosingEnrollment() throws Exception {
        var enabled = createUser("enabled", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var staged = createUser("staged", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var deleted = createUser("deleted", DEFAULT_PASSWORD, SystemRole.MEMBER);
        String legacy = TotpCipherTest.legacy(TotpCipherTest.SECRET);
        for (var u : new com.easyoa.user.domain.User[] {enabled, staged, deleted}) {
            jdbcTemplate.update("update users set totp_secret_encrypted=? where id=?", legacy, u.getId());
        }
        jdbcTemplate.update("update users set totp_enabled=true where id=?", enabled.getId());
        jdbcTemplate.update("update users set deleted_at=now() where id=?", deleted.getId());
        assertThat(migration.migrate()).isEqualTo(3);
        assertThat(migration.migrate()).isZero();
        for (String encrypted : jdbcTemplate.queryForList("select totp_secret_encrypted from users where totp_secret_encrypted is not null", String.class)) {
            assertThat(encrypted).startsWith("v2:1:");
            assertThat(cipher.decrypt(encrypted)).isEqualTo(TotpCipherTest.SECRET);
        }
        assertThat(userRepository.findById(enabled.getId()).orElseThrow().isTotpEnabled()).isTrue();
        assertThat(userRepository.findById(staged.getId()).orElseThrow().isTotpEnabled()).isFalse();
    }

    @Test void migrationIsAtomicAndDoesNotDiscardBrokenSecrets() throws Exception {
        var good = createUser("good", DEFAULT_PASSWORD, SystemRole.MEMBER);
        var broken = createUser("broken", DEFAULT_PASSWORD, SystemRole.MEMBER);
        String legacy = TotpCipherTest.legacy(TotpCipherTest.SECRET);
        jdbcTemplate.update("update users set totp_secret_encrypted=?,totp_enabled=true where id=?", legacy, good.getId());
        jdbcTemplate.update("update users set totp_secret_encrypted='v1:broken',totp_enabled=true where id=?", broken.getId());
        assertThatThrownBy(() -> migration.migrate()).isInstanceOf(com.easyoa.common.exception.ApiException.class);
        assertThat(userRepository.findById(good.getId()).orElseThrow().getTotpSecretEncrypted()).isEqualTo(legacy);
        assertThat(userRepository.findById(broken.getId()).orElseThrow().isTotpEnabled()).isTrue();
    }
}
