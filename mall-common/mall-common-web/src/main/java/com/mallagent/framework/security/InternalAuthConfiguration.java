package com.mallagent.framework.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 服务间 HMAC Token 基础设施。
 */
@Configuration
public class InternalAuthConfiguration {

    @Bean
    public ServiceTokenSigner serviceTokenSigner(InternalAuthProperties properties) {
        return new ServiceTokenSigner(properties);
    }

    @Bean
    public ServiceTokenVerifier serviceTokenVerifier(InternalAuthProperties properties) {
        return new ServiceTokenVerifier(properties);
    }
}
