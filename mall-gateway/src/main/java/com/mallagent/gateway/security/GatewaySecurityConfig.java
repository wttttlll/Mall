package com.mallagent.gateway.security;

import com.mallagent.framework.security.InternalAuthProperties;
import com.mallagent.framework.security.JwtProperties;
import com.mallagent.framework.security.JwtVerifier;
import com.mallagent.framework.security.ServiceTokenSigner;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Gateway 认证基础设施。
 */
@Configuration
public class GatewaySecurityConfig {

    @Bean
    public JwtVerifier jwtVerifier(JwtProperties properties) {
        return new JwtVerifier(properties);
    }

    @Bean
    public ServiceTokenSigner serviceTokenSigner(InternalAuthProperties properties) {
        return new ServiceTokenSigner(properties);
    }

    @Bean
    @LoadBalanced
    public WebClient.Builder loadBalancedWebClientBuilder() {
        return WebClient.builder();
    }

    @Bean
    public ReactiveTokenVersionService reactiveTokenVersionService(
            ReactiveStringRedisTemplate redisTemplate,
            WebClient.Builder loadBalancedWebClientBuilder,
            ServiceTokenSigner serviceTokenSigner) {
        return new ReactiveTokenVersionService(
                redisTemplate, loadBalancedWebClientBuilder, serviceTokenSigner);
    }
}
