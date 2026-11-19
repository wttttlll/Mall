package com.mallagent.framework.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.common.api.Result;
import com.mallagent.common.error.CommonErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 校验 /internal/** 请求的服务身份。
 *
 * <p>只接受带有效短时 HMAC 服务 Token 的请求；普通用户在 Gateway 外也无法构造。
 * 服务 Token 表示调用方服务身份，不表示最终用户身份。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class InternalServiceAuthFilter extends OncePerRequestFilter {

    private final ServiceTokenVerifier verifier;
    private final ObjectMapper objectMapper;
    private final InternalAuthProperties properties;
    private final String serviceName;
    private final StringRedisTemplate redisTemplate;

    public InternalServiceAuthFilter(ServiceTokenVerifier verifier,
                                     ObjectMapper objectMapper,
                                     InternalAuthProperties properties,
                                     @org.springframework.beans.factory.annotation.Value(
                                             "${spring.application.name:unknown}") String serviceName,
                                     StringRedisTemplate redisTemplate) {
        this.verifier = verifier;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.serviceName = serviceName;
        this.redisTemplate = redisTemplate;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        CachedBodyHttpServletRequest wrapped;
        try {
            wrapped = new CachedBodyHttpServletRequest(request);
            String method = request.getMethod();
            String path = request.getRequestURI()
                    + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
            String bodyHash = HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(wrapped.getBody()));
            ServiceTokenClaims claims = verifier.verifyClaims(
                    request.getHeader(ServiceTokenSigner.HEADER), serviceName, method, path, bodyHash);
            String caller = claims.caller();
            if (!properties.getAllowedCallers().contains(caller)) {
                throw new IllegalArgumentException("调用方服务不在白名单");
            }
            String nonceKey = "mallagent:internal:nonce:" + caller + ":" + claims.nonce();
            Boolean fresh = redisTemplate.opsForValue()
                    .setIfAbsent(nonceKey, "1", Duration.ofMinutes(5));
            if (!Boolean.TRUE.equals(fresh)) {
                throw new IllegalArgumentException("服务 Token 已使用");
            }
            request.setAttribute("internalCallerService", caller);
        } catch (IllegalArgumentException ex) {
            writeUnauthorized(response);
            return;
        } catch (java.security.NoSuchAlgorithmException ex) {
            writeUnauthorized(response);
            return;
        } catch (DataAccessException ex) {
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            objectMapper.writeValue(response.getOutputStream(),
                    Result.error(CommonErrorCode.SERVICE_UNAVAILABLE, "服务身份缓存不可用"));
            return;
        }
        filterChain.doFilter(wrapped, response);
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(),
                Result.error(CommonErrorCode.UNAUTHORIZED, "内部服务身份校验失败"));
    }
}
