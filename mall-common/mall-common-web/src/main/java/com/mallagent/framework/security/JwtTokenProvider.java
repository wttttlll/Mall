package com.mallagent.framework.security;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * RSA JWT 签发/验签门面。签发需要私钥；只验证的服务可以只配置公钥。
 */
@Component
public class JwtTokenProvider {

    public static final String CLAIM_USERNAME = JwtSigner.CLAIM_USERNAME;
    public static final String CLAIM_TOKEN_VERSION = JwtSigner.CLAIM_TOKEN_VERSION;
    public static final String CLAIM_TYPE = JwtSigner.CLAIM_TYPE;
    public static final String TYPE_ACCESS = JwtSigner.TYPE_ACCESS;
    public static final String TYPE_REFRESH = JwtSigner.TYPE_REFRESH;

    private final JwtProperties properties;
    private final JwtVerifier verifier;
    private final JwtSigner signer;

    public JwtTokenProvider(JwtProperties properties) {
        this.properties = properties;
        this.verifier = new JwtVerifier(properties);
        this.signer = canSign(properties) ? new JwtSigner(properties) : null;
    }

    public String createAccessToken(Long userId,
                                    String username,
                                    List<String> roles,
                                    List<String> permissions,
                                    int tokenVersion,
                                    String jti) {
        return requireSigner().createAccessToken(userId, username, roles, permissions, tokenVersion, jti);
    }

    public String createRefreshToken(Long userId,
                                     String username,
                                     List<String> roles,
                                     List<String> permissions,
                                     int tokenVersion,
                                     String jti) {
        return requireSigner().createRefreshToken(userId, username, roles, permissions, tokenVersion, jti);
    }

    public JwtClaims verify(String token) {
        return verifier.verify(token);
    }

    public Duration getAccessTokenTtl() {
        return properties.getAccessTokenTtl();
    }

    public Duration getRefreshTokenTtl() {
        return properties.getRefreshTokenTtl();
    }

    public static String newJti() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private JwtSigner requireSigner() {
        if (signer == null) {
            throw new IllegalStateException("当前服务未配置 JWT 私钥，不能签发 Token");
        }
        return signer;
    }

    private boolean canSign(JwtProperties properties) {
        return StringUtils.hasText(properties.getPrivateKey())
                || StringUtils.hasText(properties.getPrivateKeyPath());
    }
}
