package com.mall.common.autoconfigure;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/**
 * 强制为 {@code http.server.requests} 打开百分位直方图（Prometheus {@code _bucket}）。
 * <p>
 * 干什么：Grafana P99 依赖 {@code histogram_quantile(..._bucket)}；仅有 summary 的 count/sum/max 算不出跨实例 P99。
 * 解决啥：Nacos YAML 里带点号的 meter 名（如 http.server.requests）经常绑不上
 * {@code management.metrics.distribution.percentiles-histogram.*}，重启也出不来 bucket。
 * 怎么做：用 Micrometer {@link MeterFilter} 在注册时打开 {@code percentilesHistogram}，不依赖那段 YAML。
 */
@AutoConfiguration
@ConditionalOnClass(MeterFilter.class)
public class HttpLatencyHistogramAutoConfiguration {

    @Bean
    MeterFilter httpServerRequestsPercentileHistogram() {
        return new MeterFilter() {
            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
                // Spring MVC / WebFlux 默认 HTTP 指标名
                if ("http.server.requests".equals(id.getName())) {
                    return DistributionStatisticConfig.builder()
                            .percentilesHistogram(true)
                            .build()
                            .merge(config);
                }
                return config;
            }
        };
    }
}
