package com.mallagent.inventory.client;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.framework.security.TokenVersionResolver;
import com.mallagent.module.user.api.TokenVersionClient;
import feign.FeignException;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * mall-inventory 通过 mall-user 内部接口读取 token_version 权威值。
 */
@Component
@RequiredArgsConstructor
public class InventoryRemoteTokenVersionResolver implements TokenVersionResolver {

    private final TokenVersionClient tokenVersionClient;

    @Override
    public int resolve(Long userId) {
        try {
            return tokenVersionClient.version(userId).version();
        } catch (FeignException.NotFound ex) {
            throw new JwtException("用户不存在");
        } catch (FeignException ex) {
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE,
                    "用户服务暂不可用", ex);
        }
    }
}
