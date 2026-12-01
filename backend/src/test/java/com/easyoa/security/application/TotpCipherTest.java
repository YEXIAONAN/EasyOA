package com.easyoa.security.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

import com.easyoa.common.config.EasyOaProperties;
import com.easyoa.common.exception.ApiException;
import com.easyoa.common.exception.ErrorCode;

import static org.assertj.core.api.Assertions.*;

class TotpCipherTest {
    static final String OLD_SESSION = "synthetic-old-session-secret-for-migration-only-2026";
    static final String KEY = "aW50ZWdyYXRpb24tdG90cC1rZXktMzItYnl0ZXMtb2s=";
    static final String OTHER_KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    static final String SECRET = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP";

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @org.springframework.boot.context.properties.EnableConfigurationProperties(EasyOaProperties.class)
    static class Config {
        @org.springframework.context.annotation.Bean
        TotpCipher cipher(EasyOaProperties properties) { return new TotpCipher(properties); }
    }

    @Test void invalidMigrationSwitchFailsConfigurationBinding() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(Config.class)
                .withPropertyValues("easyoa.security.session-secret=synthetic-session-key-for-binding-tests-only",
                        "easyoa.security.totp-encryption-key=" + KEY,
                        "easyoa.security.totp-migrate-on-start=not-a-boolean")
                .run(context -> assertThat(context).hasFailed());
    }

    static EasyOaProperties properties() {
        var p = new EasyOaProperties();
        p.getSecurity().setSessionSecret("synthetic-current-session-key-for-tests-only-2026");
        p.getSecurity().setTotpEncryptionKey(KEY);
        return p;
    }

    @Test void roundTripIsVersionedAndRandomized() {
        var cipher = new TotpCipher(properties());
        String stored = cipher.encrypt(SECRET);
        assertThat(stored).startsWith("v2:1:").doesNotContain(SECRET);
        assertThat(cipher.decrypt(stored)).isEqualTo(SECRET);
        assertThat(cipher.encrypt(SECRET)).isNotEqualTo(stored);
    }
    @Test void sessionKeyCanRotateIndependently() {
        var p = properties();
        String stored = new TotpCipher(p).encrypt(SECRET);
        p.getSecurity().setSessionSecret("another-independent-session-secret-for-tests-2026");
        assertThat(new TotpCipher(p).decrypt(stored)).isEqualTo(SECRET);
    }
    @Test void legacyRequiresExplicitOriginalKey() throws Exception {
        String old = legacy(SECRET);
        unavailable(() -> new TotpCipher(properties()).decrypt(old));
        var p = properties(); p.getSecurity().setTotpLegacySessionSecret(OLD_SESSION);
        assertThat(new TotpCipher(p).decrypt(old)).isEqualTo(SECRET);
        p.getSecurity().setTotpLegacySessionSecret("wrong-original-session-secret-for-tests-only-2026");
        unavailable(() -> new TotpCipher(p).decrypt(old));
    }
    @Test void previousVersionEnablesControlledRotation() {
        var original = new TotpCipher(properties());
        String old = original.encrypt(SECRET);
        var p = properties();
        p.getSecurity().setTotpKeyVersion("2"); p.getSecurity().setTotpEncryptionKey(OTHER_KEY);
        p.getSecurity().setTotpPreviousKeyVersion("1"); p.getSecurity().setTotpPreviousKey(KEY);
        var rotated = new TotpCipher(p);
        assertThat(rotated.decrypt(old)).isEqualTo(SECRET);
        assertThat(rotated.encrypt(SECRET)).startsWith("v2:2:");
    }
    @Test void wrongKeyAndTamperingFailClosed() {
        String stored = new TotpCipher(properties()).encrypt(SECRET);
        var wrong = properties(); wrong.getSecurity().setTotpEncryptionKey(OTHER_KEY);
        unavailable(() -> new TotpCipher(wrong).decrypt(stored));
        var cipher = new TotpCipher(properties());
        for (String value : new String[] {"", "v1:!", "v2:1:AA==", "v9:1:xxx", "v2:missing:AA==", stored.substring(0, stored.length()-5) + "AAAA="}) {
            unavailable(() -> cipher.decrypt(value));
        }
        unavailable(() -> cipher.decrypt(null));
    }
    @Test void formatAndKeyVersionAreAuthenticated() {
        var p = properties(); p.getSecurity().setTotpPreviousKeyVersion("old"); p.getSecurity().setTotpPreviousKey(OTHER_KEY);
        var cipher = new TotpCipher(p);
        String stored = cipher.encrypt(SECRET);
        unavailable(() -> cipher.decrypt(stored.replace("v2:1:", "v2:old:")));
    }
    @Test void invalidConfigurationFailsBeforeUse() {
        for (String key : new String[] {"", "CHANGE_ME_BASE64_32_BYTE_TOTP_KEY", "not-base64", "c2hvcnQ="}) {
            var p = properties(); p.getSecurity().setTotpEncryptionKey(key);
            assertThatThrownBy(() -> new TotpCipher(p)).isInstanceOf(IllegalStateException.class);
        }
        var p = properties(); p.getSecurity().setTotpKeyVersion("bad:version");
        assertThatThrownBy(() -> new TotpCipher(p)).isInstanceOf(IllegalStateException.class);
        var same = properties(); same.getSecurity().setTotpEncryptionKey(Base64.getEncoder().encodeToString(sha256(same.getSecurity().getSessionSecret())));
        assertThatThrownBy(() -> new TotpCipher(same)).hasMessageContaining("独立");
    }

    static String legacy(String secret) throws Exception {
        byte[] iv = new byte[12]; Arrays.fill(iv, (byte) 11);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sha256(OLD_SESSION), "AES"), new GCMParameterSpec(128, iv));
        byte[] encrypted = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
        byte[] payload = Arrays.copyOf(iv, iv.length+encrypted.length);
        System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
        return "v1:"+Base64.getEncoder().encodeToString(payload);
    }
    private static byte[] sha256(String text) {
        try { return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    private void unavailable(ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.errorCode()).isEqualTo(ErrorCode.TOTP_SECRET_UNAVAILABLE));
    }
}
