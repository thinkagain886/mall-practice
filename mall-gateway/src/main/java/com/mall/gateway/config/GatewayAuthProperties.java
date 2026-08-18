package com.mall.gateway.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 绑定 Nacos / yml 前缀 {@code mall.gateway}（不是 {@code spring.cloud.sentinel}）。
 * <p>
 * 干什么：把白名单、内部票、灰度、支付签名、网关 QPS 收成一份 POJO，Filter / Sentinel 启动时读取。
 * 改 QPS 或灰度白名单：改 Nacos {@code mall-gateway.yaml} 后一般要<b>重启网关</b>（本仓未做 @RefreshScope）。
 * 连 Dashboard 的地址在 {@code spring.cloud.sentinel.transport}，和这里的 Sentinel QPS 不是同一段。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "mall.gateway")
public class GatewayAuthProperties {
    /** 不验 JWT 的路径，如登录/注册/刷新/支付回调 */
    private List<String> whitelist = new ArrayList<>();
    private InternalToken internalToken = new InternalToken();
    private Gray gray = new Gray();
    private Signature signature = new Signature();
    private Sentinel sentinel = new Sentinel();

    /** 网关注入、下游校验的内部票，防浏览器直打 808x */
    @Getter
    @Setter
    public static class InternalToken {
        private boolean enabled = true;
        private String value = "mall-practice-internal-token";
        private String header = "X-Internal-Token";
    }

    /**
     * 灰度：Filter 打 {@code X-Gray-Flag}，LB 按 Nacos metadata.version 选实例。
     * 验收：userIds 填登录用户 id，gray 实例 metadata=gray，该用户只进 gray。
     */
    @Getter
    @Setter
    public static class Gray {
        private boolean enabled = true;
        /** 无 gray 实例时，灰度用户是否回落到 release */
        private boolean fallbackToRelease = true;
        /** 逗号分隔用户 id，或 yaml 列表；空列表 = 无人走 gray */
        private List<String> userIds = new ArrayList<>();
        private String header = "X-Gray-Flag";
    }

    /** 路由级签名演示，默认关；打开后 /api/pay 要带 X-Sign */
    @Getter
    @Setter
    public static class Signature {
        private boolean enabled = false;
        private String secret = "mall-practice-pay-sign-secret";
        private String header = "X-Sign";
    }

    /**
     * 启动时写入 Sentinel 网关规则的阈值（代码装规则，不是 Dashboard 表单）。
     * 验收：把 seckill-qps 改成很小再压 /api/order/seckill，应先看到 HTTP 429。
     */
    @Getter
    @Setter
    public static class Sentinel {
        private double seckillQps = 50;
        private double goodsQps = 200;
        private double userQps = 100;
        private int intervalSec = 1;
        /** 秒杀按请求头限流，鉴权后才有 X-User-Id */
        private String seckillParamHeader = "X-User-Id";
    }
}
