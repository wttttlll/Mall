package com.mallagent.module.user.api;

import com.mallagent.module.user.api.dto.TokenVersionView;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * mall-user 内部权限版本查询 Feign 客户端。
 */
@FeignClient(name = "mall-user", contextId = "tokenVersionClient", path = "/internal")
public interface TokenVersionClient {

    @GetMapping("/auth/version/{userId}")
    TokenVersionView version(@PathVariable("userId") Long userId);
}
