package com.mallagent.module.user.api;

import com.mallagent.module.user.api.dto.UserBrief;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Collection;
import java.util.List;

/**
 * mall-user 内部用户查询 Feign 客户端。
 */
@FeignClient(name = "mall-user", contextId = "userQueryClient", path = "/internal")
public interface UserQueryClient {

    @GetMapping("/users/{id}")
    UserBrief findUser(@PathVariable("id") Long id);

    @PostMapping("/users/batch")
    List<UserBrief> findUsers(@RequestBody Collection<Long> ids);
}
