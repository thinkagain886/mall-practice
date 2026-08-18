package com.mall.canal.client;

import com.alibaba.otter.canal.client.CanalConnector;
import com.alibaba.otter.canal.client.CanalConnectors;
import com.alibaba.otter.canal.protocol.CanalEntry;
import com.alibaba.otter.canal.protocol.Message;
import com.mall.common.mq.CacheDeleteMsg;
import com.mall.canal.config.CanalProperties;
import com.mall.canal.metrics.CanalMetrics;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.InetSocketAddress;
import java.util.List;

/**
 * Canal TCP 客户端：serverMode=tcp 时拉 11111。官方直出 MQ 时不要启用，避免空转连不上。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "canal.tcp-client.enabled", havingValue = "true")
@RequiredArgsConstructor
public class CanalClient implements InitializingBean {
    private final CanalProperties properties;
    private final RocketMQTemplate rocketMQTemplate;
    private final StringRedisTemplate redisTemplate;
    private final CanalMetrics canalMetrics;
    private volatile boolean running = true;
    private Thread worker;

    @Override
    public void afterPropertiesSet() {
        worker = new Thread(this::loop, "canal-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private void loop() {
        while (running) {
            CanalConnector connector = CanalConnectors.newSingleConnector(
                    new InetSocketAddress(properties.getHost(), properties.getPort()),
                    properties.getDestination(),
                    properties.getUsername(),
                    properties.getPassword()
            );
            try {
                connector.connect();
                connector.subscribe("mall\\.(goods|user|seckill_goods)");
                connector.rollback();
                log.info("canal connected {}:{}", properties.getHost(), properties.getPort());
                while (running) {
                    Message message = connector.getWithoutAck(properties.getBatchSize());
                    long batchId = message.getId();
                    if (batchId == -1 || message.getEntries().isEmpty()) {
                        Thread.sleep(500);
                        continue;
                    }
                    handle(message.getEntries());
                    connector.ack(batchId);
                }
            } catch (Exception ex) {
                log.error("canal loop error, reconnect in 5s", ex);
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            } finally {
                try {
                    connector.disconnect();
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
    }

    private void handle(List<CanalEntry.Entry> entries) {
        for (CanalEntry.Entry entry : entries) {
            if (entry.getEntryType() != CanalEntry.EntryType.ROWDATA) {
                continue;
            }
            CanalEntry.RowChange change;
            try {
                change = CanalEntry.RowChange.parseFrom(entry.getStoreValue());
            } catch (Exception e) {
                continue;
            }
            CanalEntry.EventType type = change.getEventType();
            if (type != CanalEntry.EventType.INSERT && type != CanalEntry.EventType.UPDATE && type != CanalEntry.EventType.DELETE) {
                continue;
            }
            String table = entry.getHeader().getTableName();
            canalMetrics.received(table);
            for (CanalEntry.RowData row : change.getRowDatasList()) {
                String id = extractId(table, type == CanalEntry.EventType.DELETE ? row.getBeforeColumnsList() : row.getAfterColumnsList());
                CacheDeleteMsg msg = new CacheDeleteMsg(table, id, type.name(), System.currentTimeMillis());
                try {
                    rocketMQTemplate.convertAndSend("cache-delete-topic", msg);
                    canalMetrics.processed(table);
                } catch (Exception ex) {
                    canalMetrics.mqFail();
                    log.warn("mq fail, delete cache directly table={} id={}", table, id, ex);
                    deleteDirect(table, id);
                }
            }
        }
    }

    private void deleteDirect(String table, String id) {
        List<String> patterns = properties.getTableCacheMap().get(table);
        if (patterns == null) {
            return;
        }
        List<String> keys = patterns.stream().map(p -> p.replace("{id}", id)).toList();
        redisTemplate.delete(keys);
    }

    private String extractId(String table, List<CanalEntry.Column> columns) {
        String goodsId = columns.stream().filter(c -> "goods_id".equalsIgnoreCase(c.getName())).map(CanalEntry.Column::getValue).findFirst().orElse(null);
        String id = columns.stream().filter(c -> "id".equalsIgnoreCase(c.getName())).map(CanalEntry.Column::getValue).findFirst().orElse("");
        if ("seckill_goods".equals(table) && goodsId != null) {
            return goodsId;
        }
        return id;
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
        }
    }
}
