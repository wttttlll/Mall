package com.mallagent.framework.security;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 服务间认证配置。
 */
@Data
@ConfigurationProperties(prefix = "mallagent.internal")
public class InternalAuthProperties {

    /** 服务间 HMAC 共享密钥，至少 32 字节，通过环境变量/Secret 注入。 */
    private String tokenSecret;

    /** caller:target=secret；为空时回退 tokenSecret（测试/兼容）。 */
    private String pairSecrets;

    /** 允许的时钟偏差，默认 5 分钟。 */
    private Duration maxClockSkew = Duration.ofMinutes(5);

    /** 当前服务允许调用的服务名白名单；为空时拒绝所有内部调用。 */
    private Set<String> allowedCallers = new LinkedHashSet<>();
}
