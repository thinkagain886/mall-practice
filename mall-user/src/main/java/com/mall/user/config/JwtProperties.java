package com.mall.user.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "mall.jwt")
public class JwtProperties {
    private String secret = "mall-practice-jwt-secret-key-256bit-please-change";
    /** Access Token，默认 15 分钟 */
    private long accessExpirationMs = 900_000L;
    /** Refresh Token，默认 7 天 */
    private long refreshExpirationMs = 604_800_000L;
}
