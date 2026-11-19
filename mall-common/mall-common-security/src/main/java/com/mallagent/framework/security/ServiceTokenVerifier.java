package com.mallagent.framework.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * 服务间短时 HMAC Token 校验器。
 *
 * <p>校验签名、时间窗口和目标服务绑定；调用方白名单由接收服务的过滤器执行。</p>
 */
public class ServiceTokenVerifier {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final InternalAuthProperties properties;

    public ServiceTokenVerifier(InternalAuthProperties properties) {
        this.properties = properties;
        String pairs = properties.getPairSecrets();
        if (pairs != null && !pairs.isBlank()) {
            for (String pair : pairs.split(",")) {
                String[] parts = pair.split("=", 2);
                if (parts.length != 2 || parts[1].trim().getBytes(StandardCharsets.UTF_8).length < 32) {
                    throw new IllegalStateException("mallagent.internal.pair-secrets 每项至少需要 32 字节");
                }
            }
        } else if (properties.getTokenSecret() == null
                || properties.getTokenSecret().getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("mallagent.internal.token-secret 至少需要 32 字节");
        }
    }

    /**
     * 校验并返回调用方服务名；非法时抛 IllegalArgumentException。
     */
    public String verify(String token, String expectedTarget) {
        return verifyClaims(token, expectedTarget).caller();
    }

    public ServiceTokenClaims verifyClaims(String token, String expectedTarget) {
        if (token == null) {
            throw new IllegalArgumentException("缺少服务 Token");
        }
        String[] parts = token.split("\\|");
        if (parts.length != 5) {
            throw new IllegalArgumentException("服务 Token 格式不合法");
        }
        String caller = parts[0];
        String target = parts[1];
        if (target == null || !target.equals(expectedTarget)) {
            throw new IllegalArgumentException("服务 Token 目标服务不匹配");
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(parts[2]);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("服务 Token 时间戳不合法", ex);
        }
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - timestamp) > properties.getMaxClockSkew().toSeconds()) {
            throw new IllegalArgumentException("服务 Token 已过期");
        }
        String payload = caller + "|" + target + "|" + parts[2] + "|" + parts[3];
        byte[] expected = hmac(payload, caller, target);
        byte[] actual;
        try {
            actual = Base64.getUrlDecoder().decode(parts[4]);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("服务 Token 签名不合法", ex);
        }
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new IllegalArgumentException("服务 Token 签名不匹配");
        }
        return new ServiceTokenClaims(caller, parts[3], timestamp);
    }

    private String secretFor(String caller, String target) {
        String pairs = properties.getPairSecrets();
        if (pairs != null && !pairs.isBlank()) {
            String key = caller + ":" + target;
            for (String pair : pairs.split(",")) {
                String[] parts = pair.split("=", 2);
                if (parts.length == 2 && key.equals(parts[0].trim())) {
                    return parts[1].trim();
                }
            }
            throw new IllegalArgumentException("缺少服务对密钥 " + key);
        }
        return properties.getTokenSecret();
    }

    private byte[] hmac(String payload, String caller, String target) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secretFor(caller, target).getBytes(StandardCharsets.UTF_8),
                    HMAC_ALGORITHM));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("服务 Token 校验失败", ex);
        }
    }
}
