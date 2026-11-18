package com.mallagent.framework.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 由 JWT claims 构建的请求主体，不依赖用户数据库。
 */
public class JwtUserPrincipal implements AuthenticatedUser {

    private final Long userId;
    private final String username;
    private final int tokenVersion;
    private final Set<GrantedAuthority> authorities;

    public JwtUserPrincipal(Long userId,
                           String username,
                           int tokenVersion,
                           List<String> roles,
                           List<String> permissions) {
        this.userId = userId;
        this.username = username;
        this.tokenVersion = tokenVersion;
        Set<GrantedAuthority> granted = new LinkedHashSet<>();
        if (roles != null) {
            roles.forEach(role -> granted.add(new SimpleGrantedAuthority("ROLE_" + role)));
        }
        if (permissions != null) {
            permissions.forEach(permission -> granted.add(new SimpleGrantedAuthority(permission)));
        }
        this.authorities = Set.copyOf(granted);
    }

    @Override
    public Long getUserId() {
        return userId;
    }

    @Override
    public int getTokenVersion() {
        return tokenVersion;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return "";
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}
