package com.mall.order.promotion;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class DynamicPromotionService {
    private final PromotionConfig promotionConfig;
    private final PromotionStrategyFactory strategyFactory;

    public void applyPromotion(OrderContext context) {
        promotionConfig.getRules().stream()
                .filter(PromotionConfig.PromotionRule::isEnabled)
                .sorted(Comparator.comparingInt(PromotionConfig.PromotionRule::getPriority))
                .forEach(rule -> {
                    PromotionStrategy strategy = strategyFactory.getStrategy(rule.getType());
                    if (strategy.match(context)) {
                        Map<String, String> params = rule.getParams() == null ? Map.of() : rule.getParams();
                        strategy.execute(context, params);
                        log.info("promotion applied type={}", rule.getType());
                    }
                });
    }
}
