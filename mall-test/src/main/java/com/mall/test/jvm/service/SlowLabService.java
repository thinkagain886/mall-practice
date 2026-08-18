package com.mall.test.jvm.service;

import com.mall.test.jvm.JvmLabState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 场景4：慢接口 / 调用链耗时定位
 *
 * <p>三层调用链：Controller → ServiceA → ServiceB → ServiceC（慢点在 C）
 * <p>通过 Arthas trace/watch 命令定位具体慢在哪一层。
 *
 * <p>排查命令：
 * <pre>
 *   # ── Arthas trace（追踪调用链每层耗时）──────────────────
 *   # 追踪 ServiceA 及所有子调用的耗时
 *   trace com.mall.test.jvm.service.SlowLabService processA '#cost > 100'
 *
 *   # 输出示例：
 *   # `---[200ms] com.mall.test.jvm.service.SlowLabService:processA()
 *   #     `---[198ms] processB()
 *   #          `---[196ms] processC()   ← 慢点在这里！
 *
 *   # ── Arthas watch（查看入参 + 返回值 + 耗时）────────────
 *   watch com.mall.test.jvm.service.SlowLabService processC "{params,returnObj,throwExp}" -x 3
 *   # 当 processC 被调用时，打印：
 *   #   params    → 入参列表
 *   #   returnObj → 返回值
 *   #   throwExp  → 异常信息（如果有）
 *
 *   # ── Arthas tt（时间隧道，记录每次调用）──────────────────
 *   tt -t com.mall.test.jvm.service.SlowLabService processA
 *   tt -l             # 列出所有记录
 *   tt -i {index} -p  # 重放某次调用
 *
 *   # ── Arthas monitor（统计方法调用成功率/均值/最大耗时）────
 *   monitor com.mall.test.jvm.service.SlowLabService processA -c 5
 *   # 每 5 秒统计一次：调用次数、成功率、平均耗时、最大耗时
 *
 *   # ── jstack 看 WAITING 线程 ──────────────────────────────
 *   jstack {pid} | grep -A 10 "lab-slow"
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SlowLabService {

    private final JvmLabState state;

    /**
     * 入口：三层调用链
     *
     * <p>A → B → C（C 里有 sleep，是实际慢点）
     * <p>Arthas: trace SlowLabService processA '#cost > 50' 追踪耗时
     *
     * @param slowLayer  慢点在哪层：A / B / C（默认 C）
     * @param slowMs     慢点 sleep 多少 ms
     */
    public String processA(String slowLayer, int slowMs) throws InterruptedException {
        long start = System.currentTimeMillis();
        log.info("[慢调用] processA 开始，slowLayer={} slowMs={}", slowLayer, slowMs);

        // 慢点在 A：本层 sleep；否则只做 5ms 轻处理再进 B
        sleepIfLayer("A", slowLayer, slowMs, 5);
        String result = processB(slowLayer, slowMs);

        long cost = System.currentTimeMillis() - start;
        state.lastSlowMs.set(cost);
        log.info("[慢调用] processA 结束，总耗时={}ms", cost);
        return result;
    }

    /**
     * 第二层：B
     *
     * <p>Arthas trace 会显示 B 在 A 中的占比
     */
    public String processB(String slowLayer, int slowMs) throws InterruptedException {
        long start = System.currentTimeMillis();
        log.info("[慢调用] processB 开始");

        // 慢点在 B：模拟本层 DB 查询慢；否则 3ms 后进 C
        sleepIfLayer("B", slowLayer, slowMs, 3);

        String result = processC(slowLayer, slowMs);
        log.info("[慢调用] processB 结束，耗时={}ms", System.currentTimeMillis() - start);
        return result;
    }

    /**
     * 第三层：C（默认慢点）
     *
     * <p>Arthas watch 监控入参和返回值：
     * <pre>watch SlowLabService processC "{params,returnObj}" -x 2</pre>
     */
    public String processC(String slowLayer, int slowMs) throws InterruptedException {
        long start = System.currentTimeMillis();
        log.info("[慢调用] processC 开始");

        // 默认慢点在 C（blank / C）：模拟第三方 RPC；指定 A/B 时本层只做轻处理
        boolean slowHere = slowLayer == null || slowLayer.isBlank() || "C".equalsIgnoreCase(slowLayer);
        if (slowHere) {
            log.warn("[慢调用] C层慢调用模拟：sleep {}ms（模拟第三方 RPC）", slowMs);
            Thread.sleep(slowMs);
        } else {
            Thread.sleep(2);
        }

        String result = "OK from C | slowLayer=" + slowLayer + " slowMs=" + slowMs;
        log.info("[慢调用] processC 结束，耗时={}ms", System.currentTimeMillis() - start);
        return result;
    }

    /**
     * 模拟正则灾难性回溯（特殊慢调用：CPU 高但无 sleep）
     *
     * <p>典型场景：用户输入 "aaaaaaaaaaaaaaaaaaaab" 触发 (a+)+ 的指数级回溯。
     * <p>排查：Arthas trace 看到 processRegex 耗时高，thread -n 3 看 CPU。
     */
    public String processRegex(String input) {
        long start = System.currentTimeMillis();
        // 灾难性回溯正则（千万别在生产用！）
        boolean match = input.matches("(a+)+b");
        long cost = System.currentTimeMillis() - start;
        state.lastSlowMs.set(cost);
        log.warn("[慢调用-正则] input.length={} match={} cost={}ms", input.length(), match, cost);
        return String.format("input.length=%d match=%s cost=%dms", input.length(), match, cost);
    }

    /**
     * 指定层 sleep slowMs，其它层只 sleep fastMs，保证 trace 时慢点只出现在目标方法。
     */
    private void sleepIfLayer(String layer, String slowLayer, int slowMs, int fastMs)
            throws InterruptedException {
        if (layer.equalsIgnoreCase(slowLayer)) {
            log.warn("[慢调用] {}层慢调用模拟：sleep {}ms", layer, slowMs);
            Thread.sleep(slowMs);
        } else {
            Thread.sleep(fastMs);
        }
    }
}
