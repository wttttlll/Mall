package com.mallagent.framework.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 权限版本缓存服务。
 */
@Configuration
public class TokenVersionConfiguration {

    @Bean
    public TokenVersionService tokenVersionService(StringRedisTemplate redisTemplate,
                                                   TokenVersionResolver resolver) {
        return new TokenVersionService(redisTemplate, resolver);
    }
}
