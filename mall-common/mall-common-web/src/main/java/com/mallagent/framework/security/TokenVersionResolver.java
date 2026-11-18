package com.mallagent.framework.security;

/**
 * token_version 权威来源解析器。
 *
 * <p>mall-user 使用本地数据库实现；mall-app 使用用户服务内部接口实现。</p>
 */
public interface TokenVersionResolver {

    int resolve(Long userId);
}
