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
@RocketMQMessageListener(topic = "payment-success-topic", consumerGroup = "order-payment-group")
public class PaymentSuccessConsumer implements RocketMQListener<PaymentSuccessMsg> {
    private final OrderService orderService;
    private final MqIdempotent mqIdempotent;

    @Override
    public void onMessage(PaymentSuccessMsg message) {
        String id = message.orderNo() + ":" + message.payNo();
        if (!mqIdempotent.tryConsume("payment-success-topic", id)) {
            log.info("skip duplicated payment msg orderNo={}", message.orderNo());
            return;
        }
        try {
            orderService.markPaid(message.orderNo());
            log.info("order paid from mq orderNo={}", message.orderNo());
        } catch (Exception ex) {
            log.error("consume payment success fail orderNo={}", message.orderNo(), ex);
            throw ex;
        }
    }
}
