package com.mallagent.framework.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * 服务间短时 HMAC Token 签发器。
 *
 * <p>格式：caller|target|timestamp|nonce|base64url(HMAC-SHA256(secret, caller|target|timestamp|nonce))。
 * target 绑定目标服务，避免一个服务的内部令牌被直接重放到另一个服务。</p>
 */
public class ServiceTokenSigner {

    public static final String HEADER = "X-Service-Token";
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final InternalAuthProperties properties;

    public ServiceTokenSigner(InternalAuthProperties properties) {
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

    public String sign(String caller, String target) {
        return sign(caller, target, "GET", "/", "");
    }

    public String sign(String caller, String target, String method, String path, String bodyHash) {
        if (caller == null || caller.isBlank() || target == null || target.isBlank()) {
            throw new IllegalArgumentException("服务 Token 必须包含调用方和目标服务");
        }
        String safeMethod = method == null ? "" : method;
        String safePath = path == null ? "" : path;
        String safeBody = bodyHash == null ? "" : bodyHash;
        long timestamp = Instant.now().getEpochSecond();
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String payload = caller + "|" + target + "|" + safeMethod + "|" + safePath + "|"
                + safeBody + "|" + timestamp + "|" + nonce;
        return payload + "|" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(hmac(payload, caller, target));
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
            throw new IllegalStateException("服务 Token 签名失败", ex);
        }
    }
}
