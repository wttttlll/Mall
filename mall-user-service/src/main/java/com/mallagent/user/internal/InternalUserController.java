package com.mallagent.user.internal;

import com.mallagent.framework.security.TokenVersionResolver;
import com.mallagent.module.user.api.UserAddressQueryApi;
import com.mallagent.module.user.api.UserQueryApi;
import com.mallagent.module.user.api.dto.AddressSnapshot;
import com.mallagent.module.user.api.dto.UserBrief;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 仅供受信任服务调用的用户内部接口；/internal/** 由服务 Token 过滤器保护。
 */
@RestController
@RequestMapping("/internal")
public class InternalUserController {

    private final UserQueryApi userQueryApi;
    private final UserAddressQueryApi userAddressQueryApi;
    private final TokenVersionResolver tokenVersionResolver;

    public InternalUserController(UserQueryApi userQueryApi,
                                  UserAddressQueryApi userAddressQueryApi,
                                  TokenVersionResolver tokenVersionResolver) {
        this.userQueryApi = userQueryApi;
        this.userAddressQueryApi = userAddressQueryApi;
        this.tokenVersionResolver = tokenVersionResolver;
    }

    @GetMapping("/users/{id}")
    public ResponseEntity<UserBrief> findUser(@PathVariable Long id) {
        return userQueryApi.findUser(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/users/batch")
    public List<UserBrief> findUsers(@RequestBody Collection<Long> ids) {
        return userQueryApi.findUsers(ids);
    }

    @GetMapping("/users/{userId}/addresses/{addressId}")
    public ResponseEntity<AddressSnapshot> findAddress(@PathVariable Long userId,
                                                       @PathVariable Long addressId) {
        Optional<AddressSnapshot> address = userAddressQueryApi.findForUser(userId, addressId);
        return address.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/auth/version/{userId}")
    public TokenVersionView version(@PathVariable Long userId) {
        return new TokenVersionView(userId, tokenVersionResolver.resolve(userId));
    }
}
