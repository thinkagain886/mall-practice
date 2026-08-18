package com.mall.test.canal;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Canal 练习：本进程消费到的删缓存事件环形缓冲。
 * <p>
 * 解决：页面要看到「MQ 来了没有」，不必去翻 mall-canal 日志。
 * 与 mall-canal 解耦，只记录 mall-test 自己这组消费者收到的消息。
 */
@Component
public class CanalLabEventStore {

    private static final int MAX = 50;

    /** 表名、主键、事件类型、删了哪些 key、删之前 key 是否还在 */
    public record Event(long atMs, String tableName, String id, String eventType,
                        List<String> keys, boolean existedBeforeDelete) {
    }

    private final ConcurrentLinkedDeque<Event> events = new ConcurrentLinkedDeque<>();

    /** 头插，只留最近 {@value MAX} 条 */
    public void push(Event event) {
        events.addFirst(event);
        while (events.size() > MAX) {
            events.pollLast();
        }
    }

    public List<Event> list() {
        return new ArrayList<>(events);
    }

    public void clear() {
        events.clear();
    }
}
