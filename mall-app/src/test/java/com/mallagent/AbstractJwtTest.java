package com.mallagent;

import com.mallagent.support.TestJwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 为不需要 MockMvc 辅助的测试提供一致的测试 JWT 配置。
 */
public abstract class AbstractJwtTest {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        TestJwt.register(registry);
    }
}
