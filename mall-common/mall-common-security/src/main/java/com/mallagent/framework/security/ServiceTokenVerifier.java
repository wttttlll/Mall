package com.mallagent.framework.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * 服务间短时 HMAC Token 校验器。
 */
public class ServiceTokenVerifier {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final InternalAuthProperties properties;

    public ServiceTokenVerifier(InternalAuthProperties properties) {
        this.properties = properties;
        if (properties.getTokenSecret() == null
                || properties.getTokenSecret().getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("mallagent.internal.token-secret 至少需要 32 字节");
        }
    }

    /**
     * 校验并返回调用方服务名；非法时抛 IllegalArgumentException。
     */
    public String verify(String token) {
        if (token == null) {
            throw new IllegalArgumentException("缺少服务 Token");
        }
        String[] parts = token.split("\\|");
        if (parts.length != 4) {
            throw new IllegalArgumentException("服务 Token 格式不合法");
        }
        String caller = parts[0];
        long timestamp;
        try {
            timestamp = Long.parseLong(parts[1]);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("服务 Token 时间戳不合法", ex);
        }
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - timestamp) > properties.getMaxClockSkew().toSeconds()) {
            throw new IllegalArgumentException("服务 Token 已过期");
        }
        String payload = caller + "|" + parts[1] + "|" + parts[2];
        byte[] expected = hmac(payload);
        byte[] actual;
        try {
            actual = Base64.getUrlDecoder().decode(parts[3]);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("服务 Token 签名不合法", ex);
        }
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new IllegalArgumentException("服务 Token 签名不匹配");
        }
        return caller;
    }

    private byte[] hmac(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(properties.getTokenSecret().getBytes(StandardCharsets.UTF_8),
                    HMAC_ALGORITHM));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("服务 Token 校验失败", ex);
        }
    }
}
