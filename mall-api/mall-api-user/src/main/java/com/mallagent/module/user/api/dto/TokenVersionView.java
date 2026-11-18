package com.mallagent.module.user.api.dto;

/**
 * 用户权限版本内部视图。
 */
public record TokenVersionView(Long userId, int version) {
}
