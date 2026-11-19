package com.mallagent.trade.client;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.user.api.UserAddressQueryApi;
import com.mallagent.module.user.api.UserAddressQueryClient;
import com.mallagent.module.user.api.dto.AddressSnapshot;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 将 mall-user 远程地址查询适配为本地 UserAddressQueryApi 契约。
 */
@Service
@RequiredArgsConstructor
public class UserAddressQueryApiFeignAdapter implements UserAddressQueryApi {

    private final UserAddressQueryClient client;

    @Override
    public Optional<AddressSnapshot> findForUser(Long userId, Long addressId) {
        if (userId == null || addressId == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(client.findAddress(userId, addressId));
        } catch (FeignException.NotFound ex) {
            return Optional.empty();
        } catch (FeignException ex) {
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE,
                    "用户服务暂不可用", ex);
        }
    }
}
