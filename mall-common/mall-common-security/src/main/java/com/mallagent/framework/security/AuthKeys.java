package com.mallagent.framework.security;

/**
 * 认证相关 Redis Key 前缀。
 */
public final class AuthKeys {

    public static final String TOKEN_VERSION_PREFIX = "mallagent:auth:user:ver:";
    public static final String BLACKLIST_PREFIX = "mallagent:auth:blacklist:";

    private AuthKeys() {
    }
}
