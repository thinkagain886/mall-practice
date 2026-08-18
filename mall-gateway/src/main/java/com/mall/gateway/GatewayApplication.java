package com.mall.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 网关启动类（WebFlux，不是 Spring MVC）。
 * <p>
 * 干什么：唯一对外 API 入口（配合 Nginx 80 的 {@code /api}）。鉴权、内部票、灰度标、Sentinel、lb 选实例都在本进程。
 * 路由不在本地 yml，而在 Nacos DataId={@code mall-gateway.yaml}、Group={@code nacos}。
 * <p>
 * 启动：默认连 Nacos，<b>不要</b>勾选 profile {@code local}。
 * 离线：{@code NACOS_ENABLED=false} + {@code --spring.profiles.active=local} 直连 808x。
 * <p>
 * 验收步骤见 {@code docs/GATEWAY_DESIGN.md}「验收清单」。冒烟：日志出现
 * {@code Load config[dataId=mall-gateway.yaml, group=nacos] success}，再
 * {@code GET http://localhost:9000/actuator/health} 为 UP；页面走 {@code http://localhost/}（Nginx）。
 */
@SpringBootApplication
public class GatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
