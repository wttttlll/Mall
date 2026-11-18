package com.mallagent.gateway.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.gateway.filter.TraceIdGlobalFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 将 Gateway 自身异常转换为与 mall-app 一致结构的 JSON 响应。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayErrorWebExceptionHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorWebExceptionHandler.class);

    private final ObjectMapper objectMapper;

    public GatewayErrorWebExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(error);
        }

        GatewayError gatewayError = GatewayErrorMapper.resolve(error);
        String traceId = exchange.getAttribute(TraceIdGlobalFilter.TRACE_ID_ATTRIBUTE);
        if (traceId == null) {
            traceId = UUID.randomUUID().toString().replace("-", "");
            exchange.getResponse().getHeaders().set(TraceIdGlobalFilter.TRACE_ID_HEADER, traceId);
        }

        GatewayErrorResponse body = new GatewayErrorResponse(
                gatewayError.code(),
                gatewayError.message(),
                null,
                traceId,
                OffsetDateTime.now()
        );
        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException ex) {
            log.error("gateway error response serialization failed traceId={}", traceId, ex);
            bytes = ("{\"code\":" + gatewayError.code() + ",\"message\":\""
                    + gatewayError.message() + "\",\"data\":null,\"traceId\":\""
                    + traceId + "\",\"timestamp\":\"" + OffsetDateTime.now() + "\"}")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }

        HttpStatus status = gatewayError.status();
        log.warn("gateway error traceId={} method={} path={} status={} type={}",
                traceId,
                exchange.getRequest().getMethod(),
                exchange.getRequest().getURI().getRawPath(),
                status.value(),
                error.getClass().getSimpleName());

        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
