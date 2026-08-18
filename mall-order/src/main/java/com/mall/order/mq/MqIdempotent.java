package com.mall.order.mq;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

import com.mall.common.constant.RedisKeys;

@Component
@RequiredArgsConstructor
public class MqIdempotent {
    private final StringRedisTemplate redisTemplate;

    public boolean tryConsume(String topic, String msgId) {
        Boolean ok = redisTemplate.opsForValue().setIfAbsent(RedisKeys.mqConsumed(topic, msgId), "1", Duration.ofHours(24));
        return Boolean.TRUE.equals(ok);
    }
}
