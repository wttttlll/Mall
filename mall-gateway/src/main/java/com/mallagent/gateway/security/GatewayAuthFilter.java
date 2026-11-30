package com.mallagent.gateway.security;

import com.mallagent.framework.security.JwtClaims;
import com.mallagent.framework.security.JwtVerifier;
import com.mallagent.gateway.filter.PublicPaths;
import com.mallagent.gateway.web.GatewayAuthException;
import io.jsonwebtoken.JwtException;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Gateway 分布式认证：RS256 验签、黑名单、token_version。
 *
 * <p>不注入 X-User-* 身份头；业务服务必须自行验证 Authorization。</p>
 */
@Component
public class GatewayAuthFilter implements GlobalFilter, Ordered {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtVerifier jwtVerifier;
    private final ReactiveTokenVersionService tokenVersionService;

    public GatewayAuthFilter(JwtVerifier jwtVerifier,
                             ReactiveTokenVersionService tokenVersionService) {
        this.jwtVerifier = jwtVerifier;
        this.tokenVersionService = tokenVersionService;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (PublicPaths.isPublic(request.getMethod(), request.getURI().getPath())) {
            return chain.filter(exchange);
        }

        String header = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return Mono.error(new GatewayAuthException(HttpStatus.UNAUTHORIZED,
                    10001, "未认证或登录已过期"));
        }

        JwtClaims claims;
        try {
            claims = jwtVerifier.verify(header.substring(BEARER_PREFIX.length()).trim());
        } catch (JwtException | IllegalArgumentException ex) {
            return Mono.error(new GatewayAuthException(HttpStatus.UNAUTHORIZED,
                    10001, "未认证或登录已过期"));
        }
        if (!"access".equals(claims.tokenType())) {
            return Mono.error(new GatewayAuthException(HttpStatus.UNAUTHORIZED,
                    10001, "Token 类型不合法"));
        }

        return tokenVersionService.isBlacklisted(claims.jti())
                .flatMap(blacklisted -> {
                    if (Boolean.TRUE.equals(blacklisted)) {
                        return Mono.error(new GatewayAuthException(HttpStatus.UNAUTHORIZED,
                                10001, "Token 已失效"));
                    }
                    boolean highRisk = request.getURI().getPath().startsWith("/api/v1/admin/");
                    Mono<Boolean> versionCheck = highRisk
                            ? tokenVersionService.isCurrentAuthoritative(
                                    claims.userId(), claims.tokenVersion())
                            : tokenVersionService.isCurrent(claims.userId(), claims.tokenVersion());
                    return versionCheck.flatMap(current -> Boolean.TRUE.equals(current)
                            ? chain.filter(exchange)
                            : Mono.error(new GatewayAuthException(HttpStatus.UNAUTHORIZED,
                            10001, "Token 已失效")));
                });
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 2;
    }
}
