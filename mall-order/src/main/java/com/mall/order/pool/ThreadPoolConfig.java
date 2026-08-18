package com.mall.order.pool;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import com.mall.common.trace.TraceContextThreadPoolExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 秒杀热路径用平台线程 + 有界队列：需要隔离、拒绝策略、可监控。
 * 虚拟线程适合 IO 等待（Feign/MQ），不适合用 core/max/queue 模型去“限流并发”。
 * <p>
 * 秒杀 / MQ 池使用 {@link TraceContextThreadPoolExecutor}，把 SkyWalking 上下文带进工作线程，日志 [%tid] 不断。
 */
@Slf4j
@Configuration
public class ThreadPoolConfig {

    @Bean(destroyMethod = "shutdown")
    public ThreadPoolExecutor seckillExecutor() {
        int cores = Runtime.getRuntime().availableProcessors();
        MonitoredCallerRunsPolicy reject = new MonitoredCallerRunsPolicy(50);
        ThreadPoolExecutor executor = new TraceContextThreadPoolExecutor(
                cores * 2,
                cores * 4,
                60,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(500),
                new ThreadFactoryBuilder()
                        .setNameFormat("seckill-thread-%d")
                        .setUncaughtExceptionHandler((t, e) -> log.error("uncaught in {}", t.getName(), e))
                        .build(),
                reject
        );
        executor.prestartAllCoreThreads();
        return executor;
    }

    @Bean(destroyMethod = "shutdown")
    public ThreadPoolExecutor mqConsumerExecutor() {
        return new TraceContextThreadPoolExecutor(
                10, 20, 60, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(1000),
                new ThreadFactoryBuilder().setNameFormat("mq-consumer-%d").build(),
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
    }

    @Bean(destroyMethod = "close")
    public ExecutorService asyncTaskExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    public MonitoredCallerRunsPolicy seckillRejectPolicy(ThreadPoolExecutor seckillExecutor) {
        return (MonitoredCallerRunsPolicy) seckillExecutor.getRejectedExecutionHandler();
    }
}
