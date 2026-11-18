package com.mallagent.user.internal;

/**
 * 用户服务内部权限版本视图。
 */
public record TokenVersionView(Long userId, int version) {
}
