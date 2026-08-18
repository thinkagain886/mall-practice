package com.mall.common.mq;

/**
 * Canal / 业务删缓存消息。goods 服务消费后清 Caffeine L1，canal 侧已删 Redis L2。
 */
public record CacheDeleteMsg(String tableName, String id, String eventType, long timestamp) {
}
