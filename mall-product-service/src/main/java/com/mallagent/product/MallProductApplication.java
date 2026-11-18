package com.mallagent.product;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * mall-product 独立服务入口。
 */
@SpringBootApplication(
        scanBasePackages = "com.mallagent",
        exclude = UserDetailsServiceAutoConfiguration.class
)
@MapperScan("com.mallagent.module.product.mapper")
@ConfigurationPropertiesScan("com.mallagent")
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.mallagent.module.user.api")
public class MallProductApplication {

    public static void main(String[] args) {
        SpringApplication.run(MallProductApplication.class, args);
    }
}
