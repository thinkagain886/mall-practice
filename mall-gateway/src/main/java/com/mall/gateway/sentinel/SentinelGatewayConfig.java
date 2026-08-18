package com.mall.gateway.sentinel;

import com.alibaba.csp.sentinel.adapter.gateway.common.SentinelGatewayConstants;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiDefinition;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPathPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.GatewayApiDefinitionManager;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayParamFlowItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import com.mall.common.result.Result;
import com.mall.common.result.ResultCode;
import com.mall.gateway.config.GatewayAuthProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.ServerResponse;

import java.util.HashSet;
import java.util.Set;

/**
 * 启动时装网关 Sentinel 规则（主路径；Dashboard 表单是对照练习）。
 * <p>
 * 干什么：把路径收成 API 组 {@code seckill_api / goods_api / user_api}，QPS 来自 {@code mall.gateway.sentinel.*}。
 * 秒杀额外按请求头 {@code X-User-Id} 限流（每人独立配额）。超限 HTTP 429 + 统一 Result。
 * 连 Dashboard：{@code spring.cloud.sentinel.transport.dashboard=127.0.0.1:8858}，本类不配地址。
 * 验收：登录后压 {@code POST /api/order/seckill}，先网关 429，再 Order busy；控制台 http://localhost:8858 能看到 mall-gateway。
 */
@Configuration
@RequiredArgsConstructor
public class SentinelGatewayConfig {

    private final GatewayAuthProperties properties;

    @PostConstruct
    public void init() {
        GatewayAuthProperties.Sentinel sentinel = properties.getSentinel();
        Set<ApiDefinition> definitions = new HashSet<>();
        definitions.add(api("seckill_api", "/api/order/seckill/**"));
        definitions.add(api("goods_api", "/api/goods/**"));
        definitions.add(api("user_api", "/api/user/**"));
        GatewayApiDefinitionManager.loadApiDefinitions(definitions);

        int interval = Math.max(1, sentinel.getIntervalSec());
        Set<GatewayFlowRule> rules = new HashSet<>();
        GatewayFlowRule seckill = new GatewayFlowRule("seckill_api")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_CUSTOM_API_NAME)
                .setCount(sentinel.getSeckillQps())
                .setIntervalSec(interval);
        seckill.setParamItem(new GatewayParamFlowItem()
                .setParseStrategy(SentinelGatewayConstants.PARAM_PARSE_STRATEGY_HEADER)
                .setFieldName(sentinel.getSeckillParamHeader()));
        rules.add(seckill);
        rules.add(new GatewayFlowRule("goods_api")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_CUSTOM_API_NAME)
                .setCount(sentinel.getGoodsQps())
                .setIntervalSec(interval));
        rules.add(new GatewayFlowRule("user_api")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_CUSTOM_API_NAME)
                .setCount(sentinel.getUserQps())
                .setIntervalSec(interval));
        GatewayRuleManager.loadRules(rules);

        GatewayCallbackManager.setBlockHandler((exchange, t) ->
                ServerResponse.status(HttpStatus.TOO_MANY_REQUESTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(Result.fail(ResultCode.TOO_MANY_REQUESTS)));
    }

    private ApiDefinition api(String name, String pattern) {
        ApiDefinition api = new ApiDefinition(name);
        Set<ApiPredicateItem> items = new HashSet<>();
        items.add(new ApiPathPredicateItem().setPattern(pattern)
                .setMatchStrategy(SentinelGatewayConstants.URL_MATCH_STRATEGY_PREFIX));
        api.setPredicateItems(items);
        return api;
    }
}
