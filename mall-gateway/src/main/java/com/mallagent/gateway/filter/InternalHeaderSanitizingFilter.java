package com.mallagent.gateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * 清理客户端伪造的内部身份请求头。
 *
 * <p>Phase 2 仍由 mall-app 自行验证 JWT；Gateway 不注入身份头，只负责移除不可信输入。</p>
 */
@Component
public class InternalHeaderSanitizingFilter implements GlobalFilter, Ordered {

    private static final List<String> INTERNAL_HEADERS = List.of(
            "X-User-Id",
            "X-Username",
            "X-Roles",
            "X-Permissions",
            "X-Token-Version",
            "X-Token-Jti",
            "X-Token-Exp",
            "X-Internal-Token",
            "X-Gateway-Token",
            "X-System-Call",
            "X-Caller-Service"
    );

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> INTERNAL_HEADERS.forEach(headers::remove))
                .build();
        return chain.filter(exchange.mutate().request(request).build());
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }
}
