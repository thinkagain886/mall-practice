package com.mall.order.fault;

import com.mall.common.result.Result;
import com.mall.order.pool.MonitoredCallerRunsPolicy;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Slf4j
@Tag(name = "故障注入")
@Profile("!prod")
@RestController
@RequestMapping("/fault")
@RequiredArgsConstructor
public class FaultSimulateController {
    private final ThreadPoolExecutor seckillExecutor;
    private final MonitoredCallerRunsPolicy seckillRejectPolicy;
    private final JdbcTemplate jdbcTemplate;
    private final List<byte[]> leak = new ArrayList<>();
    private static final Object LOCK_A = new Object();
    private static final Object LOCK_B = new Object();

    @Operation(summary = "堆OOM：循环分配 byte[]。JVM: -XX:+HeapDumpOnOutOfMemoryError")
    @GetMapping("/oom/heap")
    public Result<Void> heapOom() {
        while (true) {
            leak.add(new byte[10 * 1024 * 1024]);
        }
    }

    @Operation(summary = "直接内存OOM")
    @GetMapping("/oom/direct-memory")
    public Result<Void> directOom() {
        List<ByteBuffer> buffers = new ArrayList<>();
        while (true) {
            buffers.add(ByteBuffer.allocateDirect(10 * 1024 * 1024));
        }
    }

    @Operation(summary = "打满秒杀线程池")
    @GetMapping("/thread/pool-full")
    public Result<Map<String, Object>> poolFull(@RequestParam(defaultValue = "200") int count) {
        for (int i = 0; i < count; i++) {
            seckillExecutor.execute(() -> {
                try {
                    TimeUnit.SECONDS.sleep(30);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        return Result.ok(Map.of(
                "active", seckillExecutor.getActiveCount(),
                "queue", seckillExecutor.getQueue().size(),
                "rejected", seckillRejectPolicy.getRejected()
        ));
    }

    @Operation(summary = "死锁。排查: arthas thread -b 或 jstack -l")
    @GetMapping("/thread/deadlock")
    public Result<Void> deadlock() {
        Thread t1 = new Thread(() -> {
            synchronized (LOCK_A) {
                sleep();
                synchronized (LOCK_B) {
                    log.info("t1 got B");
                }
            }
        }, "deadlock-t1");
        Thread t2 = new Thread(() -> {
            synchronized (LOCK_B) {
                sleep();
                synchronized (LOCK_A) {
                    log.info("t2 got A");
                }
            }
        }, "deadlock-t2");
        t1.start();
        t2.start();
        return Result.ok();
    }

    @Operation(summary = "CPU飙升。排查: 任务管理器或 WSL 内对 Linux 进程 top -H")
    @GetMapping("/thread/cpu-high")
    public Result<Void> cpuHigh() {
        Thread t = new Thread(() -> {
            while (true) {
                Math.pow(Math.random(), Math.random());
            }
        }, "cpu-burn");
        t.setDaemon(true);
        t.start();
        return Result.ok();
    }

    @Operation(summary = "慢SQL全表扫描")
    @GetMapping("/slow-sql")
    public Result<Integer> slowSql() {
        Integer n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_info WHERE amount + 0 > -1", Integer.class);
        return Result.ok(n);
    }

    @Operation(summary = "清空秒杀队列（无法真正重建线程，仅 purge）")
    @GetMapping("/recover/thread-pool")
    public Result<Integer> recover() {
        int n = seckillExecutor.getQueue().size();
        seckillExecutor.getQueue().clear();
        return Result.ok(n);
    }

    private void sleep() {
        try {
            TimeUnit.MILLISECONDS.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
