package com.mallagent.framework.security;

import io.jsonwebtoken.Jwts;

import java.security.PrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * RS256 JWT 签发器。只应在 mall-user 中使用。
 */
public class JwtSigner {

    public static final String CLAIM_USERNAME = "username";
    public static final String CLAIM_ROLES = "roles";
    public static final String CLAIM_PERMISSIONS = "perms";
    public static final String CLAIM_TOKEN_VERSION = "ver";
    public static final String CLAIM_TYPE = "type";
    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final JwtProperties properties;
    private final PrivateKey privateKey;

    public JwtSigner(JwtProperties properties) {
        this.properties = properties;
        this.privateKey = JwtKeyLoader.loadPrivateKey(properties);
    }

    public String createAccessToken(Long userId,
                                   String username,
                                   List<String> roles,
                                   List<String> permissions,
                                   int tokenVersion,
                                   String jti) {
        return createToken(userId, username, roles, permissions, tokenVersion,
                jti, TYPE_ACCESS, properties.getAccessTokenTtl());
    }

    public String createRefreshToken(Long userId,
                                    String username,
                                    List<String> roles,
                                    List<String> permissions,
                                    int tokenVersion,
                                    String jti) {
        return createToken(userId, username, roles, permissions, tokenVersion,
                jti, TYPE_REFRESH, properties.getRefreshTokenTtl());
    }

    public Duration getAccessTokenTtl() {
        return properties.getAccessTokenTtl();
    }

    public Duration getRefreshTokenTtl() {
        return properties.getRefreshTokenTtl();
    }

    private String createToken(Long userId,
                               String username,
                               List<String> roles,
                               List<String> permissions,
                               int tokenVersion,
                               String jti,
                               String type,
                               Duration ttl) {
        Instant now = Instant.now();
        return Jwts.builder()
                .header()
                .keyId(properties.getKeyId())
                .and()
                .issuer(properties.getIssuer())
                .audience()
                .add(properties.getAudience())
                .and()
                .subject(String.valueOf(userId))
                .id(jti)
                .claim(CLAIM_USERNAME, username)
                .claim(CLAIM_ROLES, roles == null ? List.of() : roles)
                .claim(CLAIM_PERMISSIONS, permissions == null ? List.of() : permissions)
                .claim(CLAIM_TOKEN_VERSION, tokenVersion)
                .claim(CLAIM_TYPE, type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
    }
}
