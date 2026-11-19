package com.mallagent.framework.security;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecurityTest {

    private final KeyPair keyPair = generate();
    private final JwtProperties properties = properties(keyPair, "mallagent", "mallagent-api");
    private final JwtSigner signer = new JwtSigner(properties);
    private final JwtVerifier verifier = new JwtVerifier(properties);

    @Test
    void validRs256TokenIsAccepted() {
        String token = signer.createAccessToken(7L, "alice",
                List.of("CUSTOMER"), List.of("order:info:read"), 3, "jti-1");
        JwtClaims claims = verifier.verify(token);
        assertThat(claims.userId()).isEqualTo(7L);
        assertThat(claims.username()).isEqualTo("alice");
        assertThat(claims.roles()).containsExactly("CUSTOMER");
        assertThat(claims.permissions()).containsExactly("order:info:read");
        assertThat(claims.tokenVersion()).isEqualTo(3);
        assertThat(claims.tokenType()).isEqualTo(JwtSigner.TYPE_ACCESS);
    }

    @Test
    void wrongPublicKeyRejectsToken() {
        JwtVerifier other = new JwtVerifier(properties(generate(), "mallagent", "mallagent-api"));
        String token = signer.createAccessToken(1L, "alice", List.of(), List.of(), 0, "jti");
        assertThatThrownBy(() -> other.verify(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        JwtProperties expired = properties(keyPair, "mallagent", "mallagent-api");
        expired.setAccessTokenTtl(Duration.ofSeconds(-1));
        String token = new JwtSigner(expired)
                .createAccessToken(1L, "alice", List.of(), List.of(), 0, "jti");
        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void wrongIssuerOrAudienceIsRejected() {
        String token = signer.createAccessToken(1L, "alice", List.of(), List.of(), 0, "jti");
        assertThatThrownBy(() -> new JwtVerifier(properties(keyPair, "other", "mallagent-api"))
                .verify(token)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> new JwtVerifier(properties(keyPair, "mallagent", "other"))
                .verify(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void unsignedTokenIsRejected() {
        String unsigned = Jwts.builder()
                .issuer("mallagent")
                .audience().add("mallagent-api").and()
                .subject("1")
                .claim("type", "access")
                .claim("ver", 0)
                .expiration(java.util.Date.from(Instant.now().plusSeconds(60)))
                .compact();
        assertThatThrownBy(() -> verifier.verify(unsigned)).isInstanceOf(JwtException.class);
    }

    @Test
    void serviceTokenSignAndVerify() {
        InternalAuthProperties internal = new InternalAuthProperties();
        internal.setTokenSecret("test-internal-secret-0123456789abcdef");
        ServiceTokenSigner signer = new ServiceTokenSigner(internal);
        ServiceTokenVerifier verifier = new ServiceTokenVerifier(internal);
        String token = signer.sign("mall-app", "mall-user");
        assertThat(verifier.verify(token, "mall-user")).isEqualTo("mall-app");
        assertThatThrownBy(() -> verifier.verify(token, "mall-product"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> verifier.verify(token + "x", "mall-user"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pairwiseSecretsCannotImpersonateAnotherCaller() {
        InternalAuthProperties app = new InternalAuthProperties();
        app.setPairSecrets("mall-app:mall-user=" + "a".repeat(32)
                + ",mall-product:mall-user=" + "p".repeat(32));
        InternalAuthProperties product = new InternalAuthProperties();
        product.setPairSecrets("mall-product:mall-user=" + "p".repeat(32));
        ServiceTokenSigner appSigner = new ServiceTokenSigner(app);
        ServiceTokenSigner productSigner = new ServiceTokenSigner(product);
        ServiceTokenVerifier verifier = new ServiceTokenVerifier(app);

        String appToken = appSigner.sign("mall-app", "mall-user");
        assertThat(verifier.verify(appToken, "mall-user")).isEqualTo("mall-app");
        assertThatThrownBy(() -> productSigner.sign("mall-app", "mall-user"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void serviceTokenBindsMethodPathAndBody() {
        InternalAuthProperties internal = new InternalAuthProperties();
        internal.setTokenSecret("test-internal-secret-0123456789abcdef");
        ServiceTokenSigner signer = new ServiceTokenSigner(internal);
        ServiceTokenVerifier verifier = new ServiceTokenVerifier(internal);
        String bodyHash = ServiceRequestSignature.bodyHash("{\"a\":1}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String token = signer.sign("mall-app", "mall-inventory", "POST",
                "/internal/inventory/reservations", bodyHash);
        assertThat(verifier.verifyClaims(token, "mall-inventory", "POST",
                "/internal/inventory/reservations", bodyHash).caller()).isEqualTo("mall-app");
        assertThatThrownBy(() -> verifier.verifyClaims(token, "mall-inventory", "PUT",
                "/internal/inventory/reservations", bodyHash))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> verifier.verifyClaims(token, "mall-inventory", "POST",
                "/internal/inventory/confirmations", bodyHash))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> verifier.verifyClaims(token, "mall-inventory", "POST",
                "/internal/inventory/reservations", "different"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private JwtProperties properties(KeyPair pair, String issuer, String audience) {
        JwtProperties properties = new JwtProperties();
        properties.setPrivateKey(Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
        properties.setPublicKey(Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        properties.setIssuer(issuer);
        properties.setAudience(audience);
        properties.setKeyId("test");
        properties.setClockSkew(Duration.ofSeconds(0));
        return properties;
    }

    private KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
