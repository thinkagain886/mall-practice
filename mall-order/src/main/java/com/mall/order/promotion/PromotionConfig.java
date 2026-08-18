package com.mall.order.promotion;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Data
@Component
@RefreshScope
@ConfigurationProperties(prefix = "promotion")
public class PromotionConfig {
    private List<PromotionRule> rules = new ArrayList<>();

    @Data
    public static class PromotionRule {
        private String type;
        private boolean enabled = true;
        private int priority = 1;
        private Map<String, String> params = new HashMap<>();
    }
}
