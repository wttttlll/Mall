package com.mallagent.gateway.web;

import com.mallagent.common.error.CommonErrorCode;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import org.springframework.cloud.gateway.support.NotFoundException;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

/**
 * 将网关/下游异常映射为稳定的 HTTP 状态与业务码。
 *
 * <p>只处理 Gateway 自身产生的异常；mall-app 的业务错误响应会原样透传。</p>
 */
public final class GatewayErrorMapper {

    private GatewayErrorMapper() {
    }

    public static GatewayError resolve(Throwable error) {
        if (error instanceof GatewayAuthException auth) {
            return new GatewayError(auth.status(), auth.code(), auth.getMessage());
        }
        if (error instanceof DataBufferLimitException) {
            return new GatewayError(HttpStatus.PAYLOAD_TOO_LARGE,
                    CommonErrorCode.BAD_REQUEST.code(), "请求体过大");
        }
        if (error instanceof ConnectTimeoutException
                || error instanceof ReadTimeoutException
                || error instanceof TimeoutException) {
            return new GatewayError(HttpStatus.GATEWAY_TIMEOUT,
                    CommonErrorCode.SERVICE_UNAVAILABLE.code(), "下游服务响应超时");
        }
        if (error instanceof ConnectException) {
            return new GatewayError(HttpStatus.SERVICE_UNAVAILABLE,
                    CommonErrorCode.SERVICE_UNAVAILABLE.code(), "无法连接下游服务");
        }
        if (error instanceof NotFoundException) {
            return new GatewayError(HttpStatus.SERVICE_UNAVAILABLE,
                    CommonErrorCode.SERVICE_UNAVAILABLE.code(), "没有可用的 mall-app 实例");
        }
        if (error instanceof ResponseStatusException responseStatusException) {
            HttpStatus status = HttpStatus.resolve(responseStatusException.getStatusCode().value());
            if (status == null) {
                return internalError();
            }
            return switch (status) {
                case NOT_FOUND -> new GatewayError(HttpStatus.NOT_FOUND,
                        CommonErrorCode.NOT_FOUND.code(), "请求路径不存在");
                case BAD_REQUEST -> new GatewayError(HttpStatus.BAD_REQUEST,
                        CommonErrorCode.BAD_REQUEST.code(), "请求参数错误");
                case PAYLOAD_TOO_LARGE -> new GatewayError(HttpStatus.PAYLOAD_TOO_LARGE,
                        CommonErrorCode.BAD_REQUEST.code(), "请求体过大");
                case SERVICE_UNAVAILABLE -> new GatewayError(HttpStatus.SERVICE_UNAVAILABLE,
                        CommonErrorCode.SERVICE_UNAVAILABLE.code(), "服务暂不可用");
                case GATEWAY_TIMEOUT -> new GatewayError(HttpStatus.GATEWAY_TIMEOUT,
                        CommonErrorCode.SERVICE_UNAVAILABLE.code(), "下游服务响应超时");
                default -> status.is4xxClientError()
                        ? new GatewayError(status, CommonErrorCode.BAD_REQUEST.code(), "请求不合法")
                        : internalError();
            };
        }
        return internalError();
    }

    private static GatewayError internalError() {
        return new GatewayError(HttpStatus.INTERNAL_SERVER_ERROR,
                CommonErrorCode.INTERNAL_ERROR.code(), "网关内部错误");
    }
}
