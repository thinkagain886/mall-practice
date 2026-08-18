package com.mall.test.jvm.scene;

import com.mall.common.result.Result;
import com.mall.test.jvm.JvmLabState;
import com.mall.test.jvm.service.ThreadLabService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 场景3：线程池耗尽 / 死锁
 *
 * <p>耗尽：POST /test/jvm/thread/exhaust?taskCount=20&holdSeconds=30
 * <p>死锁：POST /test/jvm/thread/deadlock
 */
@Tag(name = "JVM故障-线程池耗尽死锁", description = "小线程池拒绝任务 + 死锁，thread / thread -b / jstack 排查")
@RestController
@RequestMapping("/test/jvm/thread")
@RequiredArgsConstructor
public class ThreadLabController {

    private final ThreadLabService service;
    private final JvmLabState state;

    @Operation(
            summary = "打满线程池（3 工作线程 + 5 队列，超出 AbortPolicy 拒绝）",
            description = """
                    taskCount   = 提交任务数（建议 20，超过 8 会拒绝）
                    holdSeconds = 每个任务占用时长（期间 active=3 queue=5）
                    
                    排查：
                    1. Arthas: thread          → 看 lab-block-* 是否 TIMED_WAITING
                    2. Arthas: thread -n 5
                    3. jstack {pid} | findstr lab-block
                    4. GET /test/jvm/thread/status 看 active/queue
                    """
    )
    @PostMapping("/exhaust")
    public Result<Map<String, Object>> exhaust(
            @RequestParam(defaultValue = "20") int taskCount,
            @RequestParam(defaultValue = "30") int holdSeconds) {
        String msg = service.exhaustPool(taskCount, holdSeconds);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("result", msg);
        r.put("pid", ProcessHandle.current().pid());
        r.put("arthas", "thread / thread -n 5");
        return Result.ok(r);
    }

    @Operation(
            summary = "制造死锁（lab-deadlock-A 持 lockA 等 lockB，B 反之）",
            description = """
                    排查：
                    1. Arthas: thread -b     → 直接列出死锁双方
                    2. jstack {pid}          → Found one Java-level deadlock
                    3. 线程名：lab-deadlock-A / lab-deadlock-B
                    """
    )
    @PostMapping("/deadlock")
    public Result<Map<String, Object>> deadlock() {
        String msg = service.createDeadlock();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("result", msg);
        r.put("pid", ProcessHandle.current().pid());
        r.put("arthas", "thread -b");
        r.put("jstack", "jstack " + ProcessHandle.current().pid());
        return Result.ok(r);
    }

    @Operation(summary = "查看线程池状态")
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        Map<String, Object> r = new LinkedHashMap<>(state.snapshot());
        r.put("pool", service.poolStatus());
        return Result.ok(r);
    }
}
