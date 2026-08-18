package com.mall.goods.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "mall.goods.cache")
public class GoodsCacheProperties {
    /** Caffeine 最大条目（热点商品） */
    private long localMaxSize = 1000;
    /** L1 TTL 秒：短于 Redis，降低多实例脏读窗口 */
    private long localTtlSeconds = 60;
    /** Redis 详情 TTL 分钟 */
    private long redisTtlMinutes = 30;
    /** Redis 空值 TTL 分钟 */
    private long redisNullTtlMinutes = 5;
}
