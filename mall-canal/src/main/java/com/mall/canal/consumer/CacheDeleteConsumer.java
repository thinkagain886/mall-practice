package com.mall.canal.consumer;

import com.mall.common.mq.CacheDeleteMsg;
import com.mall.canal.config.CanalProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = "cache-delete-topic", consumerGroup = "cache-delete-group")
public class CacheDeleteConsumer implements RocketMQListener<CacheDeleteMsg> {
    private final CanalProperties canalProperties;
    private final StringRedisTemplate redisTemplate;

    @Override
    public void onMessage(CacheDeleteMsg message) {
        List<String> patterns = canalProperties.getTableCacheMap().get(message.tableName());
        if (patterns == null) {
            return;
        }
        List<String> keys = new ArrayList<>();
        for (String p : patterns) {
            keys.add(p.replace("{id}", message.id()));
        }
        redisTemplate.delete(keys);
        log.info("cache deleted table={} id={} keys={}", message.tableName(), message.id(), keys);
    }
}
