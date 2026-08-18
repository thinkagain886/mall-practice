package com.mall.gateway.config;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;

/**
 * 网关侧校验 Access Token（JWT）。
 * <p>
 * 干什么：用和 mall-user 相同的 HMAC 密钥验签，从 token 里取出 userId。
 * 解决啥：下游服务不验 JWT，只信网关注入的 {@code X-User-Id}；密钥必须和 user 模块一致。
 * 怎么做：
 * 1. 启动时把 {@code mall.jwt.secret} 做成 HMAC Key；
 * 2. {@code verifyWith} 验签 + 校验过期；
 * 3. 读 payload 的 {@code sub}（登录时写入的 userId）。
 */
@Component
public class GatewayJwtParser {
    /** 与 User 签发 AT 时同一把密钥，HS256 */
    private final SecretKey key;

    /**
     * @param secret yml 中 mall.jwt.secret，长度需满足 HMAC-SHA256
     */
    public GatewayJwtParser(@Value("${mall.jwt.secret}") String secret) {
        // 字符串密钥 → jjwt 要求的 SecretKey
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 验签并解析用户 ID。
     * 签名错、过期、格式坏都会抛异常，由 Filter 转成 401。
     *
     * @param token 不含 "Bearer " 前缀的 JWT 原文
     */
    public Long parseUserId(String token) {
        // 用同一把 key 验签，失败即抛
        String subject = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload()
                .getSubject(); // 登录时 subject = userId
        return Long.parseLong(subject);
    }
}
