package com.mallagent.gateway.security;

import com.mallagent.framework.security.AuthKeys;
import com.mallagent.framework.security.ServiceTokenSigner;
import com.mallagent.gateway.web.GatewayAuthException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * Gateway 权限版本/黑名单校验。Redis 只做缓存；未命中通过 mall-user 内省回源。
 */
public class ReactiveTokenVersionService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(10);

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

    private Mono<Boolean> introspect(Long userId, int tokenVersion) {
        return webClient.get()
                .uri("/internal/auth/version/{userId}", userId)
                .header(ServiceTokenSigner.HEADER, serviceTokenSigner.sign("mall-gateway"))
                .retrieve()
                .bodyToMono(TokenVersionResponse.class)
                .timeout(Duration.ofSeconds(3))
                .flatMap(response -> redisTemplate.opsForValue()
                        .set(AuthKeys.TOKEN_VERSION_PREFIX + userId,
                                String.valueOf(response.version()), CACHE_TTL)
                        .onErrorResume(ignored -> Mono.empty())
                        .thenReturn(response.version() == tokenVersion))
                .onErrorMap(WebClientResponseException.NotFound.class,
                        ex -> new GatewayAuthException(HttpStatus.UNAUTHORIZED,
                                10001, "用户不存在", ex))
                .onErrorMap(ex -> ex instanceof GatewayAuthException ? ex
                        : new GatewayAuthException(HttpStatus.SERVICE_UNAVAILABLE,
                        10503, "用户服务暂不可用", ex));
    }

    public record TokenVersionResponse(int version) {
    }
}
