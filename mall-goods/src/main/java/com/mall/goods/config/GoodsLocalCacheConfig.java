package com.mall.goods.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.mall.goods.dto.GoodsDetailResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/**
 * 热点商品详情 L1：Caffeine（进程内）。
 * L2 仍是 Redis。读路径 L1 -&gt; L2 -&gt; DB。
 * 坐标：com.github.ben-manes.caffeine:caffeine（groupId 带连字符）。
 */
@Configuration
@EnableConfigurationProperties({GoodsCacheProperties.class, GoodsFaultProperties.class})
public class GoodsLocalCacheConfig {

    @Bean
    public Cache<Long, GoodsDetailResponse> goodsDetailLocalCache(GoodsCacheProperties properties) {
        return Caffeine.newBuilder()
                .maximumSize(properties.getLocalMaxSize())
                .expireAfterWrite(properties.getLocalTtlSeconds(), TimeUnit.SECONDS)
                .recordStats()
                .build();
    }
}
