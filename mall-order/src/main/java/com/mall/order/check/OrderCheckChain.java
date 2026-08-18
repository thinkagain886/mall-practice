package com.mall.order.check;

import com.mall.order.dto.SeckillRequest;
import com.mall.order.promotion.OrderContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

@Slf4j
@Component
public class OrderCheckChain {
    private final List<OrderCheckHandler> handlers;

    public OrderCheckChain(List<OrderCheckHandler> handlers) {
        this.handlers = handlers.stream()
                .sorted(Comparator.comparingInt(OrderCheckHandler::getOrder))
                .toList();
    }

    public CheckResult execute(SeckillRequest request, OrderContext context) {
        for (OrderCheckHandler handler : handlers) {
            if (!handler.check(request, context)) {
                log.info("check blocked handler={} reason={}", handler.getClass().getSimpleName(), context.getFailReason());
                return CheckResult.fail(context.getFailReason());
            }
        }
        return CheckResult.ok();
    }
}
