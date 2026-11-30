package com.mallagent.framework.security;

import java.time.Instant;
import java.util.List;

/**
 * 通过签名校验后的 JWT 声明。
 */
public record JwtClaims(
        Long userId,
        String username,
        List<String> roles,
        List<String> permissions,
        int tokenVersion,
        String tokenType,
        String jti,
        Instant expiresAt
) {
}
