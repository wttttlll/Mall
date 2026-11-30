package com.mallagent.framework.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;

import java.security.PublicKey;
import java.time.Instant;
import java.util.List;

/**
 * RS256 JWT 验签器。Gateway、mall-app、mall-user 共用公钥和校验规则。
 */
public class JwtVerifier {

    private final JwtProperties properties;
    private final PublicKey publicKey;

    public JwtVerifier(JwtProperties properties) {
        this.properties = properties;
        this.publicKey = JwtKeyLoader.loadPublicKey(properties);
    }

    public JwtClaims verify(String token) {
        Jws<Claims> jws;
        try {
            jws = Jwts.parser()
                    .verifyWith(publicKey)
                    .requireIssuer(properties.getIssuer())
                    .clockSkewSeconds(properties.getClockSkew().toSeconds())
                    .build()
                    .parseSignedClaims(token);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new JwtException("JWT 校验失败", ex);
        }

        if (!"RS256".equals(jws.getHeader().getAlgorithm())) {
            throw new JwtException("JWT 签名算法不允许");
        }
        Claims claims = jws.getPayload();
        if (claims.getAudience() == null || !claims.getAudience().contains(properties.getAudience())) {
            throw new JwtException("JWT audience 不匹配");
        }
        Long userId;
        try {
            userId = Long.valueOf(claims.getSubject());
        } catch (NumberFormatException ex) {
            throw new JwtException("JWT subject 不合法", ex);
        }
        Integer version = claims.get(JwtSigner.CLAIM_TOKEN_VERSION, Integer.class);
        if (version == null) {
            throw new JwtException("JWT 缺少 token_version");
        }
        return new JwtClaims(
                userId,
                claims.get(JwtSigner.CLAIM_USERNAME, String.class),
                stringList(claims.get(JwtSigner.CLAIM_ROLES)),
                stringList(claims.get(JwtSigner.CLAIM_PERMISSIONS)),
                version,
                claims.get(JwtSigner.CLAIM_TYPE, String.class),
                claims.getId(),
                claims.getExpiration() == null ? Instant.now() : claims.getExpiration().toInstant()
        );
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    }
}
