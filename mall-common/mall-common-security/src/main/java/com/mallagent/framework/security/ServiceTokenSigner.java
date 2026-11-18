package com.mallagent.framework.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * 服务间短时 HMAC Token 签发器。
 *
 * <p>格式：caller|timestamp|nonce|base64url(HMAC-SHA256(secret, caller|timestamp|nonce))。</p>
 */
public class ServiceTokenSigner {

    public static final String HEADER = "X-Service-Token";
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final InternalAuthProperties properties;

    public ServiceTokenSigner(InternalAuthProperties properties) {
        this.properties = properties;
        if (properties.getTokenSecret() == null
                || properties.getTokenSecret().getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("mallagent.internal.token-secret 至少需要 32 字节");
        }
    }

    public String sign(String caller) {
        long timestamp = Instant.now().getEpochSecond();
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String payload = caller + "|" + timestamp + "|" + nonce;
        return payload + "|" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(hmac(payload));
    }

    private byte[] hmac(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(properties.getTokenSecret().getBytes(StandardCharsets.UTF_8),
                    HMAC_ALGORITHM));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("服务 Token 签名失败", ex);
        }
    }
}
