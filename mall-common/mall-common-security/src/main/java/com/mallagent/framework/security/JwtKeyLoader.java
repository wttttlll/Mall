package com.mallagent.framework.security;

import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * 从 Base64/PEM 内容或文件加载 RSA 密钥。
 */
public final class JwtKeyLoader {

    private JwtKeyLoader() {
    }

    public static PrivateKey loadPrivateKey(JwtProperties properties) {
        String pem = read(properties.getPrivateKeyPath(), properties.getPrivateKey(), "JWT private key");
        try {
            byte[] der = decodePem(pem, "PRIVATE KEY");
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (NoSuchAlgorithmException | InvalidKeySpecException ex) {
            throw new IllegalStateException("无法解析 JWT RSA 私钥", ex);
        }
    }

    public static PublicKey loadPublicKey(JwtProperties properties) {
        String pem = read(properties.getPublicKeyPath(), properties.getPublicKey(), "JWT public key");
        try {
            byte[] der = decodePem(pem, "PUBLIC KEY");
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (NoSuchAlgorithmException | InvalidKeySpecException ex) {
            throw new IllegalStateException("无法解析 JWT RSA 公钥", ex);
        }
    }

    private static String read(String path, String value, String name) {
        if (StringUtils.hasText(path)) {
            try {
                return Files.readString(Path.of(path), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new IllegalStateException("无法读取 " + name + " 文件: " + path, ex);
            }
        }
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException("缺少 " + name + " 配置");
        }
        return value;
    }

    private static byte[] decodePem(String value, String type) {
        String normalized = value.trim()
                .replace("-----BEGIN " + type + "-----", "")
                .replace("-----END " + type + "-----", "")
                .replaceAll("\\s", "");
        return Base64.getDecoder().decode(normalized);
    }
}
