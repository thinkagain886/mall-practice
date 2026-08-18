package com.mall.order.mq;

import com.mall.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = "order-timeout-topic", consumerGroup = "order-timeout-group")
public class OrderTimeoutConsumer implements RocketMQListener<OrderTimeoutMsg> {
    private final OrderService orderService;
    private final MqIdempotent mqIdempotent;

    @Override
    public void onMessage(OrderTimeoutMsg message) {
        if (!mqIdempotent.tryConsume("order-timeout-topic", message.orderNo())) {
            return;
        }
        try {
            orderService.timeoutCancel(message.orderNo(), message.goodsId());
        } catch (Exception ex) {
            log.error("timeout consume fail orderNo={}", message.orderNo(), ex);
            throw ex;
        }
    }
}
