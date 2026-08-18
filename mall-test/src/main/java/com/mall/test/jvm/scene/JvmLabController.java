package com.mall.test.jvm.scene;

import com.mall.common.result.Result;
import com.mall.test.jvm.JvmLabState;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JVM 故障演练总览：进程号 + 各场景入口。
 */
@Tag(name = "JVM故障-总览", description = "PID、堆快照、四个场景入口与 Arthas 附着命令")
@RestController
@RequestMapping("/test/jvm")
@RequiredArgsConstructor
public class JvmLabController {

    private final JvmLabState state;

    @Operation(summary = "进程信息 + 四场景状态")
    @GetMapping({"/info", "/status"})
    public Result<Map<String, Object>> info() {
        long pid = ProcessHandle.current().pid();
        Map<String, Object> r = new LinkedHashMap<>(state.snapshot());
        r.put("arthas_attach", "java -jar arthas-boot.jar " + pid);
        r.put("scenes", Map.of(
                "cpu", "/test/jvm/cpu/start",
                "memory", "/test/jvm/memory/leak",
                "thread", "/test/jvm/thread/exhaust",
                "slow", "/test/jvm/slow/call"
        ));
        r.put("docs", "mall-test/JVM_TROUBLESHOOT.md");
        return Result.ok(r);
    }
}
