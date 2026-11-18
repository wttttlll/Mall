package com.mallagent.framework.security;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * Redis 权限版本缓存与权威版本解析。
 *
 * <p>Redis 只做缓存；未命中时必须通过权威解析器确认，不能直接放行。
 * 版本变更的删除操作在数据库提交前执行，删除失败则业务事务回滚。</p>
 */
public class TokenVersionService {

    public static final String KEY_PREFIX = AuthKeys.TOKEN_VERSION_PREFIX;
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);

    private final StringRedisTemplate redisTemplate;
    private final TokenVersionResolver resolver;

    public TokenVersionService(StringRedisTemplate redisTemplate, TokenVersionResolver resolver) {
        this.redisTemplate = redisTemplate;
        this.resolver = resolver;
    }

    public boolean isCurrent(Long userId, int tokenVersion) {
        String key = KEY_PREFIX + userId;
        String cached;
        try {
            cached = redisTemplate.opsForValue().get(key);
        } catch (Exception ex) {
            throw unavailable("权限版本缓存不可用", ex);
        }
        if (cached != null) {
            try {
                return Integer.parseInt(cached) == tokenVersion;
            } catch (NumberFormatException ex) {
                redisTemplate.delete(key);
            }
        }
        int authoritative;
        try {
            authoritative = resolver.resolve(userId);
        } catch (io.jsonwebtoken.JwtException ex) {
            throw ex;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable("权限版本权威来源不可用", ex);
        }
        try {
            redisTemplate.opsForValue().set(key, String.valueOf(authoritative), CACHE_TTL);
        } catch (Exception ignored) {
            // 缓存写入失败不影响本次权威校验；下次请求会再次回源。
        }
        return authoritative == tokenVersion;
    }

    /**
     * 版本变更提交前删除缓存；删除失败必须让数据库事务回滚，避免旧版本缓存继续有效。
     */
    public void invalidateBeforeCommit(Long userId) {
        try {
            redisTemplate.delete(KEY_PREFIX + userId);
        } catch (Exception ex) {
            throw unavailable("权限版本缓存删除失败", ex);
        }
    }

    public void cache(Long userId, int version) {
        try {
            cacheStrict(userId, version);
        } catch (Exception ignored) {
            // 缓存失败时由 Gateway/服务在未命中时回源权威版本。
        }
    }

    public void cacheStrict(Long userId, int version) {
        redisTemplate.opsForValue().set(KEY_PREFIX + userId, String.valueOf(version), CACHE_TTL);
    }

    private BusinessException unavailable(String message, Exception cause) {
        return new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE, message, cause);
    }
}
