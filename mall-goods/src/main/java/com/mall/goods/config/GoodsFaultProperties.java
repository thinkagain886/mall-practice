package com.mall.goods.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 商品故障演练配置（练习环境）。
 * 详情走 Nginx→Gateway→/goods/{id} 时按概率 HTTP 500，便于 Grafana 看 5xx。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "mall.goods.fault")
public class GoodsFaultProperties {
    /**
     * 商品详情失败概率 [0,1]。0=关闭；练习默认 0.3，刷新 http://localhost/#/goods/1 即可看到。
     */
    private double detailErrorRate = 0.3;
}
