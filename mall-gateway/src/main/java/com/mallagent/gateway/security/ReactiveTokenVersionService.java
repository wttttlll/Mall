package com.mallagent.gateway.security;

import com.mallagent.framework.security.AuthKeys;
import com.mallagent.framework.security.ServiceTokenSigner;
import com.mallagent.gateway.web.GatewayAuthException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;

/**
 * Gateway 权限版本/黑名单校验。Redis 只做缓存；未命中通过 mall-user 内省回源。
 */
public class ReactiveTokenVersionService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(10);
    private static final RedisScript<Long> MONOTONIC_SET = new DefaultRedisScript<>("""
            local current = redis.call('GET', KEYS[1])
            if current then
              local n = tonumber(current)
              if n == nil then
                redis.call('DEL', KEYS[1])
              elseif n >= tonumber(ARGV[1]) then
                return 0
              end
            end
            redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
            return 1
            """, Long.class);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final WebClient webClient;
    private final ServiceTokenSigner serviceTokenSigner;

    public ReactiveTokenVersionService(ReactiveStringRedisTemplate redisTemplate,
                                       WebClient.Builder loadBalancedWebClientBuilder,
                                       ServiceTokenSigner serviceTokenSigner) {
        this.redisTemplate = redisTemplate;
        this.webClient = loadBalancedWebClientBuilder.baseUrl("http://mall-user").build();
        this.serviceTokenSigner = serviceTokenSigner;
    }

    public Mono<Boolean> isBlacklisted(String jti) {
        return redisTemplate.hasKey(AuthKeys.BLACKLIST_PREFIX + jti)
                .onErrorMap(ex -> new GatewayAuthException(HttpStatus.SERVICE_UNAVAILABLE,
                        10503, "认证缓存不可用", ex));
    }

    public Mono<Boolean> isCurrent(Long userId, int tokenVersion) {
        String key = AuthKeys.TOKEN_VERSION_PREFIX + userId;
        return redisTemplate.opsForValue().get(key)
                .onErrorMap(ex -> new GatewayAuthException(HttpStatus.SERVICE_UNAVAILABLE,
                        10503, "认证缓存不可用", ex))
                .flatMap(value -> {
                    try {
                        return Mono.just(Integer.parseInt(value) == tokenVersion);
                    } catch (NumberFormatException ex) {
                        return redisTemplate.delete(key).then(introspect(userId, tokenVersion));
                    }
                })
                .switchIfEmpty(introspect(userId, tokenVersion));
    }

    /**
     * 高敏感管理接口使用：跳过缓存，直接回源用户服务权威版本。
     */
    public Mono<Boolean> isCurrentAuthoritative(Long userId, int tokenVersion) {
        return introspect(userId, tokenVersion);
    }

    private Mono<Boolean> introspect(Long userId, int tokenVersion) {
        return webClient.get()
                .uri("/internal/auth/version/{userId}", userId)
                .header(ServiceTokenSigner.HEADER,
                        serviceTokenSigner.sign("mall-gateway", "mall-user", "GET", "/internal/auth/version/" + userId, ""))
                .retrieve()
                .bodyToMono(TokenVersionResponse.class)
                .timeout(Duration.ofSeconds(3))
                .flatMap(response -> setMonotonic(userId, response.version())
                        .onErrorResume(ignored -> Mono.empty())
                        .thenReturn(response.version() == tokenVersion))
                .onErrorMap(WebClientResponseException.NotFound.class,
                        ex -> new GatewayAuthException(HttpStatus.UNAUTHORIZED,
                                10001, "用户不存在", ex))
                .onErrorMap(ex -> ex instanceof GatewayAuthException ? ex
                        : new GatewayAuthException(HttpStatus.SERVICE_UNAVAILABLE,
                        10503, "用户服务暂不可用", ex));
    }

    private Mono<Long> setMonotonic(Long userId, int version) {
        return redisTemplate.execute(MONOTONIC_SET,
                        List.of(AuthKeys.TOKEN_VERSION_PREFIX + userId),
                        List.of(String.valueOf(version), String.valueOf(CACHE_TTL.toMillis())))
                .next();
    }

    public record TokenVersionResponse(int version) {
    }
}
