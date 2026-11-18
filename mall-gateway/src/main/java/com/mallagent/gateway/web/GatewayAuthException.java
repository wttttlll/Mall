package com.mallagent.gateway.web;

import org.springframework.http.HttpStatus;

/**
 * Gateway 认证/授权基础设施异常。
 */
public class GatewayAuthException extends RuntimeException {

    private final HttpStatus status;
    private final int code;

    public GatewayAuthException(HttpStatus status, int code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public GatewayAuthException(HttpStatus status, int code, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public int code() {
        return code;
    }
}
