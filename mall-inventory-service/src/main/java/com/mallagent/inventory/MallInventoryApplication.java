package com.mallagent.inventory;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication(
        scanBasePackages = "com.mallagent",
        exclude = UserDetailsServiceAutoConfiguration.class
)
@MapperScan({"com.mallagent.module.inventory.mapper", "com.mallagent.inventory.internal"})
@ConfigurationPropertiesScan("com.mallagent")
@EnableDiscoveryClient
@EnableFeignClients(basePackages = {
        "com.mallagent.module.product.api",
        "com.mallagent.module.user.api"
})
public class MallInventoryApplication {

    public static void main(String[] args) {
        SpringApplication.run(MallInventoryApplication.class, args);
    }
}
