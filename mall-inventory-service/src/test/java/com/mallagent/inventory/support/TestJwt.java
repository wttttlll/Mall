package com.mallagent.inventory.support;

import com.mallagent.framework.security.JwtProperties;
import com.mallagent.framework.security.JwtSigner;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

/**
 * 测试 RS256 密钥与 Token 工厂。仅用于测试，不进入生产配置。
 */
public final class TestJwt {

    private static final KeyPair KEY_PAIR = generate();
    private static final JwtProperties PROPERTIES = properties();
    private static final JwtSigner SIGNER = new JwtSigner(PROPERTIES);

    private static final List<String> ADMIN_PERMISSIONS = List.of(
            "system:user", "system:user:read", "system:user:update",
            "system:user:assign-role", "system:user:reset-password",
            "system:role", "system:role:read", "system:role:create",
            "system:role:update", "system:role:delete", "system:role:assign-permission",
            "system:permission", "system:permission:read",
            "product", "product:category", "product:category:read", "product:category:create",
            "product:category:update", "product:category:delete",
            "product:brand", "product:brand:read", "product:brand:create",
            "product:brand:update", "product:brand:delete",
            "product:spu", "product:spu:read", "product:spu:create",
            "product:spu:update", "product:spu:delete", "product:spu:on-shelf", "product:spu:off-shelf",
            "product:sku", "product:sku:read", "product:sku:create",
            "product:sku:update", "product:sku:delete",
            "product:spec", "product:spec:read", "product:spec:create",
            "product:spec:update", "product:spec:delete",
            "inventory", "inventory:stock", "inventory:stock:read", "inventory:stock:adjust",
            "inventory:flow", "inventory:flow:read",
            "order", "order:info", "order:info:read", "order:info:ship",
            "aftersale", "aftersale:order", "aftersale:order:read",
            "aftersale:order:review", "aftersale:order:complete"
    );

    private TestJwt() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("mallagent.jwt.public-key", () -> base64(KEY_PAIR.getPublic().getEncoded()));
        registry.add("mallagent.jwt.private-key", () -> base64(KEY_PAIR.getPrivate().getEncoded()));
        registry.add("mallagent.jwt.issuer", () -> "mallagent");
        registry.add("mallagent.jwt.audience", () -> "mallagent-api");
        registry.add("mallagent.jwt.key-id", () -> "test-key");
        registry.add("mallagent.internal.token-secret",
                () -> "test-internal-secret-0123456789abcdef");
    }

    public static String accessToken(Long userId,
                                     String username,
                                     List<String> roles,
                                     List<String> permissions,
                                     int version) {
        return SIGNER.createAccessToken(userId, username, roles, permissions, version,
                "test-" + userId + "-" + System.nanoTime());
    }

    public static String refreshToken(Long userId,
                                      String username,
                                      List<String> roles,
                                      List<String> permissions,
                                      int version) {
        return SIGNER.createRefreshToken(userId, username, roles, permissions, version,
                "test-refresh-" + userId + "-" + System.nanoTime());
    }

    public static List<String> adminPermissions() {
        return ADMIN_PERMISSIONS;
    }

    private static JwtProperties properties() {
        JwtProperties properties = new JwtProperties();
        properties.setPrivateKey(base64(KEY_PAIR.getPrivate().getEncoded()));
        properties.setPublicKey(base64(KEY_PAIR.getPublic().getEncoded()));
        properties.setIssuer("mallagent");
        properties.setAudience("mallagent-api");
        properties.setKeyId("test-key");
        properties.setClockSkew(Duration.ofSeconds(30));
        return properties;
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String base64(byte[] value) {
        return Base64.getEncoder().encodeToString(value);
    }
}
