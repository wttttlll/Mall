package com.mallagent.gateway.web;

import org.springframework.http.HttpStatus;

/**
 * 网关自身错误的 HTTP 状态与业务码。
 */
public record GatewayError(HttpStatus status, int code, String message) {
}
