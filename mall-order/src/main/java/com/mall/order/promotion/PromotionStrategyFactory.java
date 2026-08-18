package com.mall.order.promotion;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

@Component
public class PromotionStrategyFactory {
    private final Map<String, PromotionStrategy> strategyMap;

    public PromotionStrategyFactory(List<PromotionStrategy> strategies) {
        this.strategyMap = strategies.stream()
                .collect(Collectors.toMap(PromotionStrategy::getType, Function.identity()));
    }

    public PromotionStrategy getStrategy(String type) {
        return strategyMap.getOrDefault(type, NoopStrategy.INSTANCE);
    }

    static final class NoopStrategy implements PromotionStrategy {
        static final NoopStrategy INSTANCE = new NoopStrategy();

        @Override
        public String getType() {
            return "NOOP";
        }

        @Override
        public boolean match(OrderContext ctx) {
            return false;
        }

        @Override
        public void execute(OrderContext ctx, Map<String, String> params) {
            // skip
        }
    }
}
