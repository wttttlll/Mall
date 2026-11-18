package com.mallagent.product.support;

import com.mallagent.module.user.api.dto.AddressSnapshot;
import com.mallagent.module.user.api.dto.UserBrief;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * mall-app 测试的合成用户/地址目录。测试不访问用户数据库或用户服务。
 */
public final class TestUsers {

    private static final AtomicLong NEXT_ID = new AtomicLong(
            1_000_000L + (System.currentTimeMillis() % 1_000_000L) * 1000);
    private static final Map<String, TestUser> USERS = new LinkedHashMap<>();
    private static final AtomicLong NEXT_ADDRESS_ID = new AtomicLong(500_000L);
    private static final Map<Long, Long> ADDRESS_OWNER = new LinkedHashMap<>();

    private TestUsers() {
    }

    public static TestUser register(String username) {
        return USERS.computeIfAbsent(username, key -> new TestUser(
                NEXT_ID.incrementAndGet(), key, "评测用户", List.of("CUSTOMER"), List.of(), 0));
    }

    public static TestUser admin() {
        return USERS.computeIfAbsent("admin", key -> new TestUser(
                1L, key, "系统管理员", List.of("SUPER_ADMIN"), TestJwt.adminPermissions(), 0));
    }

    public static TestUser find(String username) {
        return USERS.get(username);
    }

    public static Optional<TestUser> find(Long id) {
        return findById(id);
    }

    public static Optional<TestUser> findById(Long id) {
        return USERS.values().stream().filter(user -> user.id().equals(id)).findFirst();
    }

    public static List<UserBrief> briefs(List<Long> ids) {
        List<UserBrief> result = new ArrayList<>();
        for (Long id : ids) {
            find(id).ifPresent(user -> result.add(
                    new UserBrief(user.id(), user.username(), user.nickname())));
        }
        return result;
    }

    public static void assignRole(String username, String roleCode) {
        TestUser user = register(username);
        if ("OPERATOR".equals(roleCode)) {
            USERS.put(username, new TestUser(user.id(), username, user.nickname(),
                    List.of("OPERATOR"), operatorPermissions(), user.version()));
        } else if ("SUPER_ADMIN".equals(roleCode)) {
            USERS.put(username, new TestUser(user.id(), username, user.nickname(),
                    List.of("SUPER_ADMIN"), TestJwt.adminPermissions(), user.version()));
        } else {
            USERS.put(username, new TestUser(user.id(), username, user.nickname(),
                    List.of(roleCode), List.of(), user.version()));
        }
    }

    public static AddressSnapshot address() {
        return new AddressSnapshot("测试收货人", "13800138000",
                "广东省", "深圳市", "南山区", "科技园测试地址", "518000");
    }

    public static long createAddress(String token) {
        long userId = userIdFromToken(token);
        long addressId = NEXT_ADDRESS_ID.incrementAndGet();
        ADDRESS_OWNER.put(addressId, userId);
        return addressId;
    }

    public static Optional<AddressSnapshot> findAddress(Long userId, Long addressId) {
        Long owner = ADDRESS_OWNER.get(addressId);
        if (owner == null || !owner.equals(userId)) {
            return Optional.empty();
        }
        return Optional.of(address());
    }

    private static long userIdFromToken(String token) {
        String[] parts = token.split("\\.");
        if (parts.length < 2) {
            return -1L;
        }
        String json = new String(java.util.Base64.getUrlDecoder().decode(parts[1]),
                java.nio.charset.StandardCharsets.UTF_8);
        int index = json.indexOf("\"sub\":\"");
        if (index < 0) {
            return -1L;
        }
        int start = index + 7;
        int end = json.indexOf('"', start);
        return Long.parseLong(json.substring(start, end));
    }

    private static List<String> operatorPermissions() {
        return List.of(
                "system:user", "system:user:read",
                "system:role", "system:role:read",
                "system:permission", "system:permission:read",
                "product", "product:category", "product:category:read",
                "product:brand", "product:brand:read",
                "product:spu", "product:spu:read",
                "product:sku", "product:sku:read",
                "product:spec", "product:spec:read",
                "inventory", "inventory:stock", "inventory:stock:read",
                "inventory:flow", "inventory:flow:read",
                "order", "order:info", "order:info:read",
                "aftersale", "aftersale:order", "aftersale:order:read"
        );
    }

    public record TestUser(Long id,
                           String username,
                           String nickname,
                           List<String> roles,
                           List<String> permissions,
                           int version) {

        public Long getId() {
            return id;
        }
    }
}
