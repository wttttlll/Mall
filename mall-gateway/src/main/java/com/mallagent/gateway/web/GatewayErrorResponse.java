package com.mallagent.gateway.web;

import java.time.OffsetDateTime;

/**
 * 与 mall-app 统一响应体保持一致的最小错误响应。
 *
 * <p>Gateway 不依赖 Servlet/MDC，因此显式传入 traceId。</p>
 */
public record GatewayErrorResponse(
        int code,
        String message,
        Object data,
        String traceId,
        OffsetDateTime timestamp
) {
}
