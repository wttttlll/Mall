package com.mallagent.module.user.api;

import com.mallagent.module.user.api.dto.AddressSnapshot;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * mall-user 内部地址查询 Feign 客户端。
 */
@FeignClient(name = "mall-user", contextId = "userAddressQueryClient", path = "/internal")
public interface UserAddressQueryClient {

    @GetMapping("/users/{userId}/addresses/{addressId}")
    AddressSnapshot findAddress(@PathVariable("userId") Long userId,
                                @PathVariable("addressId") Long addressId);
}
