package com.mallagent.framework.security;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;

/**
 * Redis 权限版本缓存与权威版本解析。
 *
 * <p>Redis 只做缓存；未命中时必须通过权威解析器确认，不能直接放行。
 * 版本变更的删除操作在数据库提交前执行，删除失败则业务事务回滚。
 * 缓存写入使用单调递增脚本，避免并发请求把旧版本写回新版本之后。</p>
 */
public class TokenVersionService {

    public static final String KEY_PREFIX = AuthKeys.TOKEN_VERSION_PREFIX;
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);

    /**
     * 仅当缓存不存在、缓存损坏或新版本更大时写入。
     * 返回 1 表示写入，0 表示已有不小于新版本的缓存。
     */
    private static final DefaultRedisScript<Long> MONOTONIC_SET = new DefaultRedisScript<>("""
            local current = redis.call('GET', KEYS[1])
            if current then
              local n = tonumber(current)
              if n == nil then
                redis.call('DEL', KEYS[1])
              elseif n >= tonumber(ARGV[1]) then
                return 0
              end
            end
            redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
            return 1
            """, Long.class);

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
                try {
                    redisTemplate.delete(key);
                } catch (Exception deleteEx) {
                    throw unavailable("权限版本缓存清理失败", deleteEx);
                }
            }
        }
        int authoritative = resolveAuthoritative(userId);
        cacheQuietly(userId, authoritative);
        return authoritative == tokenVersion;
    }

    /**
     * 高敏感管理接口使用：跳过 Redis 缓存，直接读取权威版本。
     * 缓存只作为后续低风险请求的加速副本，不能替代本次校验。
     */
    public boolean isCurrentAuthoritative(Long userId, int tokenVersion) {
        int authoritative = resolveAuthoritative(userId);
        cacheQuietly(userId, authoritative);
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
        cacheQuietly(userId, version);
    }

    public void cacheStrict(Long userId, int version) {
        try {
            setMonotonic(userId, version);
        } catch (Exception ex) {
            throw unavailable("权限版本缓存写入失败", ex);
        }
    }

    private int resolveAuthoritative(Long userId) {
        try {
            return resolver.resolve(userId);
        } catch (io.jsonwebtoken.JwtException ex) {
            throw ex;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable("权限版本权威来源不可用", ex);
        }
    }

    private void cacheQuietly(Long userId, int version) {
        try {
            setMonotonic(userId, version);
        } catch (Exception ignored) {
            // 缓存写入失败不影响本次权威校验；下次请求会再次回源。
        }
    }

    private void setMonotonic(Long userId, int version) {
        redisTemplate.execute(MONOTONIC_SET,
                List.of(KEY_PREFIX + userId),
                String.valueOf(version),
                String.valueOf(CACHE_TTL.toMillis()));
    }

    private BusinessException unavailable(String message, Exception cause) {
        return new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE, message, cause);
    }
}
