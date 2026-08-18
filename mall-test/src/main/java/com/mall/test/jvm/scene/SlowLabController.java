package com.mall.test.jvm.scene;

import com.mall.common.result.Result;
import com.mall.test.jvm.JvmLabState;
import com.mall.test.jvm.service.SlowLabService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 场景4：慢接口 / 三层调用链
 *
 * <p>触发：GET /test/jvm/slow/call?slowLayer=C&slowMs=800
 * <p>正则：GET /test/jvm/slow/regex?n=20
 */
@Tag(name = "JVM故障-慢接口定位", description = "三层调用链 sleep，Arthas trace / watch / tt / monitor")
@RestController
@RequestMapping("/test/jvm/slow")
@RequiredArgsConstructor
public class SlowLabController {

    private final SlowLabService service;
    private final JvmLabState state;

    @Operation(
            summary = "三层调用链（A→B→C），指定哪一层 sleep",
            description = """
                    slowLayer = A / B / C（默认 C，模拟第三方 RPC）
                    slowMs    = 该层 sleep 毫秒
                    
                    排查（另开终端反复调本接口）：
                    1. trace com.mall.test.jvm.service.SlowLabService processA '#cost>100'
                    2. watch com.mall.test.jvm.service.SlowLabService processC '{params,returnObj}' -x 2
                    3. tt -t com.mall.test.jvm.service.SlowLabService processA
                    4. monitor com.mall.test.jvm.service.SlowLabService processA -c 5
                    """
    )
    @GetMapping("/call")
    public Result<Map<String, Object>> call(
            @RequestParam(defaultValue = "C") String slowLayer,
            @RequestParam(defaultValue = "800") int slowMs) throws InterruptedException {
        String msg = service.processA(slowLayer, slowMs);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("result", msg);
        r.put("costMs", state.lastSlowMs.get());
        r.put("trace", "trace com.mall.test.jvm.service.SlowLabService processA '#cost>100'");
        r.put("watch", "watch com.mall.test.jvm.service.SlowLabService processC '{params,returnObj}' -x 2");
        return Result.ok(r);
    }

    @Operation(
            summary = "正则灾难性回溯（CPU 高且慢，无 Thread.sleep）",
            description = "n=重复 a 的个数，建议 20~25。过大可能卡死线程。"
    )
    @GetMapping("/regex")
    public Result<String> regex(@RequestParam(defaultValue = "20") int n) {
        String input = "a".repeat(Math.min(n, 28)) + "b";
        return Result.ok(service.processRegex(input));
    }
}
