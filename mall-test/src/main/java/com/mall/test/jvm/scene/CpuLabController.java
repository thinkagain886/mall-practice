package com.mall.test.jvm.scene;

import com.mall.common.result.Result;
import com.mall.test.jvm.JvmLabState;
import com.mall.test.jvm.service.CpuLabService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 场景1：CPU 飙高
 *
 * <p>触发：POST /test/jvm/cpu/start?mode=LOOP&threads=2
 * <p>停止：POST /test/jvm/cpu/stop
 */
@Tag(name = "JVM故障-CPU飙高", description = "触发死循环/热点计算，用 Arthas thread -n 3 定位")
@RestController
@RequestMapping("/test/jvm/cpu")
@RequiredArgsConstructor
public class CpuLabController {

    private final CpuLabService service;
    private final JvmLabState   state;

    @Operation(
        summary = "触发 CPU 飙高",
        description = """
            mode=LOOP  — 纯死循环，CPU 立刻打满
            mode=CALC  — 素数计算热点，更接近真实场景（如正则回溯）
            threads    — 启动几个压测线程（建议 1~4）
            
            触发后排查步骤：
            1. Arthas: thread -n 3         → 找 CPU 最高的线程
            2. Arthas: thread {id}          → 看该线程堆栈
            3. Shell:  top -Hp {pid}        → Linux 下精确到线程CPU
            4. Shell:  jstack {pid} | grep -A 20 {nid转16进制}
            """
    )
    @PostMapping("/start")
    public Result<Map<String, Object>> start(
            @RequestParam(defaultValue = "LOOP")    String mode,
            @RequestParam(defaultValue = "2")       int    threads) {
        String msg = "CALC".equalsIgnoreCase(mode) ? service.startCalc(threads) : service.startLoop(threads);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("mode",    mode);
        r.put("threads", threads);
        r.put("pid",     ProcessHandle.current().pid());
        r.put("result",  msg);
        r.put("arthas",  "执行：thread -n 3");
        r.put("tip",     "观察 Arthas Dashboard 的 CPU 列，或执行 thread -n 3 找热点线程");
        return Result.ok(r);
    }

    @Operation(summary = "停止 CPU 压测")
    @PostMapping("/stop")
    public Result<String> stop() {
        return Result.ok(service.stop());
    }

    @Operation(summary = "查看当前状态")
    @GetMapping("/status")
    public Result<Object> status() {
        return Result.ok(state.snapshot());
    }
}
