package com.mallagent.trade.client;

import com.mallagent.common.error.CommonErrorCode;
import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.user.api.UserQueryApi;
import com.mallagent.module.user.api.UserQueryClient;
import com.mallagent.module.user.api.dto.UserBrief;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 将 mall-user 远程查询适配为本地 UserQueryApi 契约。
 */
@Service
@RequiredArgsConstructor
public class UserQueryApiFeignAdapter implements UserQueryApi {

    private final UserQueryClient client;

    @Override
    public Optional<UserBrief> findUser(Long userId) {
        if (userId == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(client.findUser(userId));
        } catch (FeignException.NotFound ex) {
            return Optional.empty();
        } catch (FeignException ex) {
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE,
                    "用户服务暂不可用", ex);
        }
    }

    @Override
    public List<UserBrief> findUsers(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        try {
            List<UserBrief> users = client.findUsers(userIds);
            return users == null ? List.of() : users;
        } catch (FeignException ex) {
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE,
                    "用户服务暂不可用", ex);
        }
    }
}
