package com.mall.test.jvm.scene;

import com.mall.common.result.Result;
import com.mall.test.jvm.JvmLabState;
import com.mall.test.jvm.service.MemoryLabService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 场景2：内存泄漏 → OOM
 *
 * <p>触发：POST /test/jvm/memory/leak?blockKB=512&blocks=20
 * <p>持续泄漏：POST /test/jvm/memory/start?blockKB=256&intervalMs=200
 * <p>释放：POST /test/jvm/memory/clear
 */
@Tag(name = "JVM故障-内存泄漏OOM", description = "static List 持有大对象，jstat/jmap/heapdump 排查")
@RestController
@RequestMapping("/test/jvm/memory")
@RequiredArgsConstructor
public class MemoryLabController {

    private final MemoryLabService service;
    private final JvmLabState state;

    @Operation(
            summary = "一次性泄漏（往 static List 塞 byte[]）",
            description = """
                    blockKB = 每块大小（默认 512KB）
                    blocks  = 分配几块
                    
                    排查：
                    1. jstat -gcutil {pid} 1000   → 看 O 区持续上涨、FGC 无效
                    2. Arthas: dashboard / heap / memory
                    3. jmap -dump:format=b,file=heap.hprof {pid}
                    4. MAT 打开 hprof → Leak Suspects → JvmLabState.LEAK_STORE
                    """
    )
    @PostMapping("/leak")
    public Result<Map<String, Object>> leak(
            @RequestParam(defaultValue = "512") int blockKB,
            @RequestParam(defaultValue = "20") int blocks) {
        String msg = service.leak(blockKB, blocks);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("result", msg);
        r.put("heap", service.heapStatus());
        r.put("pid", ProcessHandle.current().pid());
        r.put("jstat", "jstat -gcutil " + ProcessHandle.current().pid() + " 1000");
        return Result.ok(r);
    }

    @Operation(summary = "后台持续泄漏直到 OOM 或手动停止")
    @PostMapping("/start")
    public Result<String> start(
            @RequestParam(defaultValue = "256") int blockKB,
            @RequestParam(defaultValue = "200") int intervalMs) {
        return Result.ok(service.startLeak(blockKB, intervalMs));
    }

    @Operation(summary = "清空泄漏列表并提示 GC")
    @PostMapping("/clear")
    public Result<String> clear() {
        return Result.ok(service.clearLeak());
    }

    @Operation(summary = "查看堆 + 泄漏状态")
    @GetMapping("/status")
    public Result<Object> status() {
        Map<String, Object> r = new LinkedHashMap<>(state.snapshot());
        r.put("heap", service.heapStatus());
        return Result.ok(r);
    }
}
