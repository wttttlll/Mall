package com.mallagent.bootstrap.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Phase 2 Nacos 配置读取/刷新验证探针。
 *
 * <p>只读取一个无副作用的演示配置项，不参与业务逻辑；用于确认远程配置已加载，
 * 以及 refreshEnabled 时 EnvironmentChangeEvent 能观察到变化。</p>
 */
@Component
public class NacosConfigProbe implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(NacosConfigProbe.class);
    private static final String DEMO_KEY = "mallagent.config.demo";

    private final Environment environment;

    public NacosConfigProbe(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Nacos config probe startup: {}={}", DEMO_KEY, value());
    }

    @EventListener(EnvironmentChangeEvent.class)
    public void onEnvironmentChange(EnvironmentChangeEvent event) {
        if (event.getKeys().contains(DEMO_KEY)) {
            log.info("Nacos config probe refreshed: {}={}", DEMO_KEY, value());
        }
    }

    private String value() {
        return environment.getProperty(DEMO_KEY, "local-default");
    }
}
