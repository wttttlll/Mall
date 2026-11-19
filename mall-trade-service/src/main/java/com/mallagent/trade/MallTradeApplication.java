package com.mallagent.trade;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.mallagent", exclude = UserDetailsServiceAutoConfiguration.class)
@MapperScan({"com.mallagent.module.order.mapper", "com.mallagent.module.cart.mapper", "com.mallagent.module.order.intent", "com.mallagent.trade.outbox"})
@ConfigurationPropertiesScan("com.mallagent")
@EnableDiscoveryClient
@EnableScheduling
@EnableFeignClients(basePackages = {"com.mallagent.module.user.api", "com.mallagent.module.product.api", "com.mallagent.module.inventory.api"})
public class MallTradeApplication {
    public static void main(String[] args) { SpringApplication.run(MallTradeApplication.class, args); }
}
