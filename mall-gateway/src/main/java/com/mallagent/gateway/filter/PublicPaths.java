package com.mallagent.gateway.filter;

import org.springframework.http.HttpMethod;
import org.springframework.util.AntPathMatcher;

/**
 * Gateway 公开路径白名单；与 mall-app/mall-user 的公开接口保持一致。
 */
public final class PublicPaths {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private PublicPaths() {
    }

    public static boolean isPublic(HttpMethod method, String path) {
        if (path == null) {
            return false;
        }
        if ("/api/v1/system/health".equals(path)) {
            return true;
        }
        if (HttpMethod.POST.equals(method)
                && ("/api/v1/auth/register".equals(path)
                || "/api/v1/auth/login".equals(path)
                || "/api/v1/auth/refresh".equals(path))) {
            return true;
        }
        return HttpMethod.GET.equals(method)
                && MATCHER.match("/api/v1/products/**", path);
    }
}
