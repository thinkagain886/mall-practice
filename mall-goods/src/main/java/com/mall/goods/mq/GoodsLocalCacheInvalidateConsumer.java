package com.mall.goods.mq;

import com.mall.common.mq.CacheDeleteMsg;
import com.mall.goods.service.GoodsLocalCacheService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Canal 已删 Redis L2；此处清本机 Caffeine L1，避免本地脏读。
 * BROADCASTING：每个 goods 实例都失效自己的 L1。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "mall.mq.enabled", havingValue = "true")
@RocketMQMessageListener(
        topic = "cache-delete-topic",
        consumerGroup = "goods-l1-invalidate-group",
        messageModel = MessageModel.BROADCASTING
)
public class GoodsLocalCacheInvalidateConsumer implements RocketMQListener<CacheDeleteMsg> {
    private final GoodsLocalCacheService localCache;

    @Override
    public void onMessage(CacheDeleteMsg message) {
        if (!"goods".equals(message.tableName()) && !"seckill_goods".equals(message.tableName())) {
            return;
        }
        try {
            Long id = Long.parseLong(message.id());
            localCache.evict(id);
            log.info("L1 evicted table={} id={}", message.tableName(), id);
        } catch (NumberFormatException ex) {
            log.warn("invalid cache delete id={}", message.id());
        }
    }
}
