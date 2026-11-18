package com.mallagent.module.user.service;

import com.mallagent.framework.security.TokenVersionResolver;
import com.mallagent.module.user.entity.SysUser;
import com.mallagent.module.user.mapper.SysUserMapper;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * mall-user 本地数据库权限版本解析。
 */
@Component
@RequiredArgsConstructor
public class LocalTokenVersionResolver implements TokenVersionResolver {

    private final SysUserMapper userMapper;

    @Override
    public int resolve(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new JwtException("用户不存在");
        }
        return user.getTokenVersion() == null ? 0 : user.getTokenVersion();
    }
}
