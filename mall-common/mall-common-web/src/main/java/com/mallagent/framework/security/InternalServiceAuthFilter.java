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
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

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

    public InternalServiceAuthFilter(ServiceTokenVerifier verifier, ObjectMapper objectMapper) {
        this.verifier = verifier;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String caller = verifier.verify(request.getHeader(ServiceTokenSigner.HEADER));
            request.setAttribute("internalCallerService", caller);
        } catch (IllegalArgumentException ex) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            objectMapper.writeValue(response.getOutputStream(),
                    Result.error(CommonErrorCode.UNAUTHORIZED, "内部服务身份校验失败"));
            return;
        }
        filterChain.doFilter(request, response);
    }
}
