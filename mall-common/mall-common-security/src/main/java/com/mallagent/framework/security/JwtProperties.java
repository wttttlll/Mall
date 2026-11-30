package com.mallagent.framework.security;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * RS256 JWT 配置。
 *
 * <p>私钥只允许存在于 mall-user；Gateway 和 mall-app 只配置公钥。
 * 密钥支持 Base64 DER/PEM 内容或文件路径，生产环境通过 Secret/环境变量注入。</p>
 */
@Data
@ConfigurationProperties(prefix = "mallagent.jwt")
public class JwtProperties {

    /** Base64 编码的 PKCS#8 私钥（或完整 PEM 内容）。 */
    private String privateKey;

    /** Base64 编码的 X.509 公钥（或完整 PEM 内容）。 */
    private String publicKey;

    /** 私钥文件路径；优先于 privateKey。 */
    private String privateKeyPath;

    /** 公钥文件路径；优先于 publicKey。 */
    private String publicKeyPath;

    private String issuer = "mallagent";

    private String audience = "mallagent-api";

    /** JWT Header kid，用于公钥轮换。 */
    private String keyId = "mallagent-2026-11";

    private Duration accessTokenTtl = Duration.ofMinutes(30);

    private Duration refreshTokenTtl = Duration.ofDays(7);

    /** 允许的时钟偏差，默认 30 秒。 */
    private Duration clockSkew = Duration.ofSeconds(30);
}
