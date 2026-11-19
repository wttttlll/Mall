package com.mallagent;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * MallAgent 启动类。
 *
 * <p>排除默认内存用户自动配置：本项目使用自定义 JWT 认证。</p>
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@MapperScan({
        "com.mallagent.module.aftersale.mapper",
        "com.mallagent.module.cart.mapper",
        "com.mallagent.module.favorite.mapper",
        "com.mallagent.module.inventory.mapper",
        "com.mallagent.module.order.mapper",
        "com.mallagent.module.payment.mapper",
        "com.mallagent.module.review.mapper",
        "com.mallagent.outbox",
        "com.mallagent.module.order.intent"
})
@ConfigurationPropertiesScan("com.mallagent")
@EnableFeignClients(basePackages = {
        "com.mallagent.module.user.api",
        "com.mallagent.module.inventory.api",
        "com.mallagent.module.product.api",
        "com.mallagent.module.order.api"
})
public class MallAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(MallAgentApplication.class, args);
    }
}
