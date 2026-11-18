package com.mallagent.user;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * mall-user 独立服务入口。
 */
@SpringBootApplication(
        scanBasePackages = "com.mallagent",
        exclude = UserDetailsServiceAutoConfiguration.class
)
@MapperScan("com.mallagent.module.user.mapper")
@ConfigurationPropertiesScan("com.mallagent")
@EnableDiscoveryClient
@EnableScheduling
public class MallUserApplication {

    public static void main(String[] args) {
        SpringApplication.run(MallUserApplication.class, args);
    }
}
