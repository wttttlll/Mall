package com.mallagent.framework.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mallagent.common.api.Result;
import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 基于 RS256 JWT claims 的请求认证过滤器。
 *
 * <p>不加载用户数据库；权限来自已验签的 roles/perms，token_version 通过 Redis +
 * 权威解析器校验。认证基础设施不可用时返回 503，不降级放行。</p>
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider tokenProvider;
    private final TokenBlacklistService blacklistService;
    private final TokenVersionService tokenVersionService;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider,
                                   TokenBlacklistService blacklistService,
                                   TokenVersionService tokenVersionService,
                                   ObjectMapper objectMapper) {
        this.tokenProvider = tokenProvider;
        this.blacklistService = blacklistService;
        this.tokenVersionService = tokenVersionService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = header.substring(BEARER_PREFIX.length()).trim();
        try {
            JwtClaims claims = tokenProvider.verify(token);
            if (!JwtTokenProvider.TYPE_ACCESS.equals(claims.tokenType())) {
                filterChain.doFilter(request, response);
                return;
            }
            if (blacklistService.isBlacklisted(claims.jti())) {
                filterChain.doFilter(request, response);
                return;
            }
            boolean highRisk = request.getRequestURI().startsWith("/api/v1/admin/");
            boolean versionCurrent = highRisk
                    ? tokenVersionService.isCurrentAuthoritative(claims.userId(), claims.tokenVersion())
                    : tokenVersionService.isCurrent(claims.userId(), claims.tokenVersion());
            if (!versionCurrent) {
                filterChain.doFilter(request, response);
                return;
            }

            JwtUserPrincipal principal = new JwtUserPrincipal(
                    claims.userId(),
                    claims.username(),
                    claims.tokenVersion(),
                    claims.roles(),
                    claims.permissions()
            );
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
            authentication.setDetails(new JwtTokenDetails(claims.jti(), claims.expiresAt()));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (BusinessException ex) {
            writeUnavailable(response);
            return;
        } catch (JwtException | IllegalArgumentException ex) {
            SecurityContextHolder.clearContext();
        }

        filterChain.doFilter(request, response);
    }

    private void writeUnavailable(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(),
                Result.error(CommonErrorCode.SERVICE_UNAVAILABLE, "认证服务暂不可用"));
    }
}
