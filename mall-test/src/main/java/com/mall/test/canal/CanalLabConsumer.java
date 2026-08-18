package com.mall.test.canal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mall.common.redis.RedisClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * 订 Canal Server 直出的 {@code canal-binlog}（官方 RocketMQ 模式）。
 * <p>
 * 不连 11111，不经过 mall-canal。只处理 mall.goods / mall.user，删对应 Redis。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = "canal-binlog",
        consumerGroup = "mall-test-canal-lab-group",
        messageModel = MessageModel.CLUSTERING
)
public class CanalLabConsumer implements RocketMQListener<String> {

    private static final Set<String> TABLES = Set.of("goods", "user");

    private final RedisClient redis;
    private final CanalLabEventStore store;
    private final ObjectMapper objectMapper;

    @Override
    public void onMessage(String body) {
        if (body == null || body.isBlank()) {
            return;
        }
        CanalFlatMessage msg;
        try {
            msg = objectMapper.readValue(body, CanalFlatMessage.class);
        } catch (Exception ex) {
            log.warn("[Canal练习] 无法解析 Canal JSON，确认 canal.mq.flatMessage=true body={}",
                    body.length() > 200 ? body.substring(0, 200) : body);
            return;
        }
        if (Boolean.TRUE.equals(msg.isDdl()) || msg.table() == null) {
            return;
        }
        if (!TABLES.contains(msg.table())) {
            return;
        }
        String id = msg.extractPk();
        List<String> keys = CanalLabCacheKeys.keysOf(msg.table(), id);
        boolean existed = false;
        for (String key : keys) {
            if (Boolean.TRUE.equals(redis.exists(key))) {
                existed = true;
            }
            redis.del(key);
        }
        store.push(new CanalLabEventStore.Event(
                System.currentTimeMillis(),
                msg.table(),
                id,
                msg.type(),
                keys,
                existed
        ));
        log.info("[Canal练习] 官方MQ table={} id={} type={} keys={} existedBefore={}",
                msg.table(), id, msg.type(), keys, existed);
    }
}
