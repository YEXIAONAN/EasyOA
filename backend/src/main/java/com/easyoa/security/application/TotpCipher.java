package com.easyoa.security.application;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.easyoa.common.config.EasyOaProperties;
import com.easyoa.common.exception.ApiException;
import com.easyoa.common.exception.ErrorCode;

/** AES-256-GCM：v2:keyVersion:base64(iv|ciphertext|tag)，格式和版本均纳入 AAD。 */
@Component
public class TotpCipher {
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private final Map<String, SecretKeySpec> keys = new HashMap<>();
    private final String activeVersion;
    private final SecretKeySpec legacyKey;
    private final SecureRandom random = new SecureRandom();

    public TotpCipher(EasyOaProperties properties) {
        var security = properties.getSecurity();
        if (security.getSessionSecret() == null || security.getSessionSecret().length() < 32) {
            throw new IllegalStateException("EASYOA_SESSION_SECRET 必须至少为 32 字符");
        }
        this.activeVersion = requireVersion(security.getTotpKeyVersion());
        byte[] active = decodeKey(security.getTotpEncryptionKey());
        if (security.getTotpEncryptionKey().equals(security.getSessionSecret())
                || Arrays.equals(active, sha256(security.getSessionSecret()))) {
            throw new IllegalStateException("TOTP 加密密钥必须独立于会话密钥");
        }
        keys.put(activeVersion, new SecretKeySpec(active, "AES"));
        if (hasText(security.getTotpPreviousKey()) || hasText(security.getTotpPreviousKeyVersion())) {
            String previous = requireVersion(security.getTotpPreviousKeyVersion());
            byte[] previousKey = decodeKey(security.getTotpPreviousKey());
            if (previous.equals(activeVersion) || Arrays.equals(active, previousKey)) {
                throw new IllegalStateException("TOTP 新旧密钥及版本必须不同");
            }
            keys.put(previous, new SecretKeySpec(previousKey, "AES"));
        }
        String legacy = security.getTotpLegacySessionSecret();
        if (hasText(legacy) && (legacy.length() < 32 || legacy.contains("CHANGE_ME"))) {
            throw new IllegalStateException("EASYOA_TOTP_LEGACY_SESSION_SECRET 配置无效");
        }
        legacyKey = hasText(legacy) ? new SecretKeySpec(sha256(legacy), "AES") : null;
    }

    public String encrypt(String plaintext) {
        String header = "v2:" + activeVersion + ":";
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(activeVersion), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(header.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] payload = Arrays.copyOf(iv, iv.length + encrypted.length);
            System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
            return header + Base64.getEncoder().encodeToString(payload);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("TOTP 加密失败");
        }
    }

    /** 缺失或无法解密均明确失败；启用 MFA 的调用方不得降级为未绑定。 */
    public String decrypt(String stored) {
        try {
            String header;
            SecretKeySpec key;
            if (stored != null && stored.startsWith("v1:")) {
                header = "v1:";
                key = legacyKey;
            } else {
                String[] parts = stored == null ? new String[0] : stored.split(":", 3);
                if (parts.length != 3 || !parts[0].equals("v2")) throw new IllegalArgumentException();
                header = parts[0] + ":" + parts[1] + ":";
                key = keys.get(parts[1]);
            }
            if (key == null) throw new IllegalArgumentException();
            byte[] payload = Base64.getDecoder().decode(stored.substring(header.length()));
            if (payload.length <= IV_LENGTH + TAG_BITS / 8) throw new IllegalArgumentException();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, Arrays.copyOf(payload, IV_LENGTH)));
            if (header.startsWith("v2:")) cipher.updateAAD(header.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(payload, IV_LENGTH, payload.length - IV_LENGTH), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.TOTP_SECRET_UNAVAILABLE);
        }
    }

    public boolean usesActiveKey(String stored) { return stored != null && stored.startsWith("v2:" + activeVersion + ":"); }

    private static String requireVersion(String version) {
        if (version == null || !version.matches("[A-Za-z0-9_-]{1,32}")) {
            throw new IllegalStateException("TOTP 密钥版本必须为 1–32 位字母、数字、下划线或连字符");
        }
        return version;
    }

    private static byte[] decodeKey(String value) {
        try {
            if (value == null || value.contains("CHANGE_ME")) throw new IllegalArgumentException();
            byte[] decoded = Base64.getDecoder().decode(value);
            if (decoded.length != 32) throw new IllegalArgumentException();
            return decoded;
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("EASYOA_TOTP_ENCRYPTION_KEY / PREVIOUS_KEY 必须为 Base64 编码的 32 字节独立随机密钥");
        }
    }

    private static boolean hasText(String value) { return value != null && !value.isBlank(); }
    private static byte[] sha256(String value) {
        try { return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)); }
        catch (GeneralSecurityException ex) { throw new IllegalStateException("SHA-256 不可用"); }
    }
}
