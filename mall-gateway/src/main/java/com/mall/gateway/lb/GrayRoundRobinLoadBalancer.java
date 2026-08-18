package com.mall.gateway.lb;

import com.mall.common.constant.HeaderConstants;
import com.mall.gateway.config.GatewayAuthProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.DefaultResponse;
import org.springframework.cloud.client.loadbalancer.EmptyResponse;
import org.springframework.cloud.client.loadbalancer.Request;
import org.springframework.cloud.client.loadbalancer.RequestDataContext;
import org.springframework.cloud.client.loadbalancer.Response;
import org.springframework.cloud.loadbalancer.core.NoopServiceInstanceListSupplier;
import org.springframework.cloud.loadbalancer.core.ReactorServiceInstanceLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.http.HttpHeaders;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * 灰度感知的负载均衡：读请求头 {@code X-Gray-Flag}，对照实例 metadata {@code version}。
 * <p>
 * gray 用户 → 只选 version=gray；没有 gray 且 fallbackToRelease=true → 回落 release。
 * 普通用户 → 只选非 gray（同组内 RoundRobin）。
 * 验收：goods 一实例 8082 release、一实例 18082 + {@code NACOS_INSTANCE_VERSION=gray}；
 * 白名单用户请求只打 18082 日志，其它用户只打 8082。摘流≠灰度：Stop 实例后 Nacos 列表消失才叫摘流。
 */
@Slf4j
public class GrayRoundRobinLoadBalancer implements ReactorServiceInstanceLoadBalancer {

    private final String serviceId;
    private final ObjectProvider<ServiceInstanceListSupplier> supplierProvider;
    private final GatewayAuthProperties properties;
    private final AtomicInteger position = new AtomicInteger(0);

    public GrayRoundRobinLoadBalancer(ObjectProvider<ServiceInstanceListSupplier> supplierProvider,
                                      String serviceId,
                                      GatewayAuthProperties properties) {
        this.serviceId = serviceId;
        this.supplierProvider = supplierProvider;
        this.properties = properties;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Mono<Response<ServiceInstance>> choose(Request request) {
        ServiceInstanceListSupplier supplier = supplierProvider.getIfAvailable(NoopServiceInstanceListSupplier::new);
        return supplier.get(request).next().map(instances -> select(instances, request));
    }

    @SuppressWarnings("rawtypes")
    private Response<ServiceInstance> select(List<ServiceInstance> instances, Request request) {
        if (instances == null || instances.isEmpty()) {
            log.warn("no instances for serviceId={}", serviceId);
            return new EmptyResponse();
        }
        GatewayAuthProperties.Gray gray = properties.getGray();
        if (!gray.isEnabled()) {
            return new DefaultResponse(pick(instances));
        }
        String flag = resolveGrayFlag(request, gray);
        List<ServiceInstance> grayInstances = instances.stream()
                .filter(i -> "gray".equalsIgnoreCase(metaVersion(i)))
                .collect(Collectors.toList());
        List<ServiceInstance> releaseInstances = instances.stream()
                .filter(i -> !"gray".equalsIgnoreCase(metaVersion(i)))
                .collect(Collectors.toList());

        if ("gray".equalsIgnoreCase(flag)) {
            if (!grayInstances.isEmpty()) {
                return new DefaultResponse(pick(grayInstances));
            }
            if (gray.isFallbackToRelease() && !releaseInstances.isEmpty()) {
                log.debug("gray fallback to release serviceId={}", serviceId);
                return new DefaultResponse(pick(releaseInstances));
            }
            return new EmptyResponse();
        }
        List<ServiceInstance> target = releaseInstances.isEmpty() ? instances : releaseInstances;
        return new DefaultResponse(pick(target));
    }

    @SuppressWarnings("rawtypes")
    private String resolveGrayFlag(Request request, GatewayAuthProperties.Gray gray) {
        String headerName = gray.getHeader() == null || gray.getHeader().isBlank()
                ? HeaderConstants.GRAY_FLAG
                : gray.getHeader();
        Object ctx = request.getContext();
        if (ctx instanceof RequestDataContext dataContext && dataContext.getClientRequest() != null) {
            HttpHeaders headers = dataContext.getClientRequest().getHeaders();
            String v = headers.getFirst(headerName);
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return "release";
    }

    private static String metaVersion(ServiceInstance instance) {
        if (instance.getMetadata() == null) {
            return "release";
        }
        String v = instance.getMetadata().get("version");
        return v == null || v.isBlank() ? "release" : v;
    }

    private ServiceInstance pick(List<ServiceInstance> instances) {
        int pos = Math.abs(position.getAndIncrement());
        return instances.get(pos % instances.size());
    }
}
