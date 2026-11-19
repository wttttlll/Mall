package com.mallagent.framework.security;

public record ServiceTokenClaims(String caller, String nonce, long timestamp,
                                 String method, String path, String bodyHash) {
}
