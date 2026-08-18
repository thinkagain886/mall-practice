package com.mall.gateway.lb;

import com.mall.gateway.config.GatewayAuthProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.loadbalancer.annotation.LoadBalancerClients;
import org.springframework.cloud.loadbalancer.core.ReactorLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.cloud.loadbalancer.support.LoadBalancerClientFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * 给所有 {@code lb://} 路由挂 {@link GrayRoundRobinLoadBalancer}。
 * {@code mall.gateway.gray.enabled=false} 时本配置不生效，退回框架默认轮询。
 */
@Configuration
@LoadBalancerClients(defaultConfiguration = GrayLoadBalancerClientsConfig.GrayLoadBalancerConfig.class)
@ConditionalOnProperty(prefix = "mall.gateway.gray", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GrayLoadBalancerClientsConfig {

    public static class GrayLoadBalancerConfig {
        @Bean
        public ReactorLoadBalancer<ServiceInstance> reactorServiceInstanceLoadBalancer(
                Environment environment,
                LoadBalancerClientFactory loadBalancerClientFactory,
                GatewayAuthProperties properties) {
            String name = environment.getProperty(LoadBalancerClientFactory.PROPERTY_NAME);
            return new GrayRoundRobinLoadBalancer(
                    loadBalancerClientFactory.getLazyProvider(name, ServiceInstanceListSupplier.class),
                    name,
                    properties);
        }
    }
}
