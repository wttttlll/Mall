package com.mallagent.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayFilterTest {

    @Test
    void traceIdIsPreservedAndForwarded() {
        TraceIdGlobalFilter filter = new TraceIdGlobalFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/products")
                        .header(TraceIdGlobalFilter.TRACE_ID_HEADER, "phase2trace123456")
                        .build());
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, current -> {
            forwarded.set(current);
            return Mono.empty();
        }).block();
        exchange.getResponse().setComplete().block();

        assertThat(forwarded.get()).isNotNull();
        assertThat(forwarded.get().getRequest().getHeaders()
                .getFirst(TraceIdGlobalFilter.TRACE_ID_HEADER)).isEqualTo("phase2trace123456");
        assertThat(exchange.getResponse().getHeaders()
                .getFirst(TraceIdGlobalFilter.TRACE_ID_HEADER)).isEqualTo("phase2trace123456");
        assertThat((String) exchange.getAttribute(TraceIdGlobalFilter.TRACE_ID_ATTRIBUTE))
                .isEqualTo("phase2trace123456");
    }

    @Test
    void invalidTraceIdIsReplaced() {
        TraceIdGlobalFilter filter = new TraceIdGlobalFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/products")
                        .header(TraceIdGlobalFilter.TRACE_ID_HEADER, "bad value!")
                        .build());
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, current -> {
            forwarded.set(current);
            return Mono.empty();
        }).block();

        String traceId = forwarded.get().getRequest().getHeaders()
                .getFirst(TraceIdGlobalFilter.TRACE_ID_HEADER);
        assertThat(traceId).matches("[0-9a-f]{32}");
    }

    @Test
    void forgedInternalHeadersAreRemovedButAuthorizationIsKept() {
        InternalHeaderSanitizingFilter filter = new InternalHeaderSanitizingFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                        .header("X-User-Id", "1")
                        .header("X-Permissions", "system:user:read")
                        .header("X-Internal-Token", "forged")
                        .build());
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, current -> {
            forwarded.set(current);
            return Mono.empty();
        }).block();

        HttpHeaders headers = forwarded.get().getRequest().getHeaders();
        assertThat(headers.getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer token");
        assertThat(headers.getFirst("X-User-Id")).isNull();
        assertThat(headers.getFirst("X-Permissions")).isNull();
        assertThat(headers.getFirst("X-Internal-Token")).isNull();
    }
}
