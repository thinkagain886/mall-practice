package com.mall.test.sentinel;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.param.ParamFlowItem;
import com.alibaba.csp.sentinel.slots.block.flow.param.ParamFlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.param.ParamFlowRuleManager;
import com.alibaba.csp.sentinel.slots.system.SystemRule;
import com.alibaba.csp.sentinel.slots.system.SystemRuleManager;
import com.mall.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sentinel 练习 Controller
 *
 * <p>覆盖四种规则：
 * <ol>
 *   <li>流控规则（FlowRule）    — QPS 限流 / 并发线程数限流 / 关联限流 / 链路限流</li>
 *   <li>熔断降级（DegradeRule） — 慢调用比例 / 异常比例 / 异常数</li>
 *   <li>热点参数（ParamFlow）   — 对某个参数值单独限流</li>
 *   <li>系统规则（SystemRule）  — 全局 QPS / Load / CPU 阈值保护</li>
 * </ol>
 *
 * <p>规则配置方式：
 * <ul>
 *   <li>代码硬编码（本文件）    — 启动即生效，便于练习理解</li>
 *   <li>Sentinel Dashboard     — http://localhost:8858 动态推送</li>
 *   <li>Nacos 持久化           — 规则写 Nacos，重启不丢失</li>
 * </ul>
 */
@Tag(name = "Sentinel练习", description = "限流 / 熔断降级 / 热点参数 / 系统规则")
@Slf4j
@RestController
@RequestMapping("/test/sentinel/lab")
public class SentinelLabController {

    // 统计计数器（用于压测展示）
    private final AtomicLong totalReq     = new AtomicLong();
    private final AtomicLong passReq      = new AtomicLong();
    private final AtomicLong blockedReq   = new AtomicLong();
    private final AtomicLong degradedReq  = new AtomicLong();

    // ================================================================
    // ■ 一、流控规则（FlowRule）
    //
    // 资源（Resource）= 接口 URL 或 @SentinelResource 的 value
    // Grade：QPS（每秒请求数）或 THREAD（并发线程数）
    // Strategy：DIRECT（直接）/ RELATE（关联）/ CHAIN（链路）
    // ControlBehavior：REJECT（快速失败）/ WARM_UP（预热）/ RATE_LIMITER（排队等待）
    // ================================================================

    /**
     * 动态设置 QPS 流控规则
     *
     * <p>参数说明：
     * <ul>
     *   <li>resource  — 资源名，对应下面受保护的接口</li>
     *   <li>qps       — 每秒允许通过的请求数</li>
     *   <li>behavior  — 超出后的行为：0=快速失败 1=预热 2=排队等待</li>
     * </ul>
     */
    @Operation(summary = "【流控】设置 QPS 限流规则",
            description = "resource=受保护的资源名，qps=每秒阈值，behavior：0=快速失败 1=Warm Up 2=排队等待")
    @PostMapping("/flow/rule")
    public Result<Map<String, Object>> setFlowRule(
            @RequestParam(defaultValue = "sentinel-lab-qps") String resource,
            @RequestParam(defaultValue = "5") int qps,
            @RequestParam(defaultValue = "0") int behavior) {

        FlowRule rule = new FlowRule();
        rule.setResource(resource);
        rule.setGrade(RuleConstant.FLOW_GRADE_QPS);      // QPS 模式
        rule.setCount(qps);                               // 阈值
        rule.setControlBehavior(behavior);                // 超出后行为
        if (behavior == RuleConstant.CONTROL_BEHAVIOR_WARM_UP) {
            rule.setWarmUpPeriodSec(10);                  // 预热时间10秒
        }
        if (behavior == RuleConstant.CONTROL_BEHAVIOR_RATE_LIMITER) {
            rule.setMaxQueueingTimeMs(500);               // 排队最长等待500ms
        }
        FlowRuleManager.loadRules(Collections.singletonList(rule));

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("resource", resource);
        r.put("qps_threshold", qps);
        r.put("behavior", switch (behavior) {
            case 0 -> "快速失败（超出直接报 FlowException）";
            case 1 -> "Warm Up 预热（10s内逐步升到阈值）";
            case 2 -> "排队等待（超出排队，等待超500ms才拒绝）";
            default -> "未知";
        });
        r.put("tip", "规则已生效，现在用压测按钮连续请求 /flow/pass 观察效果");
        log.info("[Sentinel-流控] resource={} qps={} behavior={}", resource, qps, behavior);
        return Result.ok(r);
    }

    /**
     * 受 QPS 流控保护的接口
     *
     * <p>用 @SentinelResource 注解标记资源，blockHandler 处理限流时的响应。
     */
    @Operation(summary = "【流控】受保护接口（连续快速调用触发限流）",
            description = "每秒超过 QPS 阈值后返回 429。先用「设置规则」定好阈值，再用压测发请求")
    @GetMapping("/flow/pass")
    @SentinelResource(value = "sentinel-lab-qps", blockHandler = "flowBlockHandler")
    public Result<Map<String, Object>> flowPass(
            @RequestParam(defaultValue = "test") String userId) {
        totalReq.incrementAndGet();
        passReq.incrementAndGet();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", "PASS");
        r.put("userId", userId);
        r.put("pass", passReq.get());
        r.put("blocked", blockedReq.get());
        return Result.ok(r);
    }

    /**
     * 并发线程数限流接口（模拟慢接口）
     *
     * <p>每次请求会 sleep 一段时间，配合「线程数流控」观察效果。
     */
    @Operation(summary = "【流控】线程数限流（模拟慢接口）",
            description = "接口故意慢 500m   s，线程数超过阈值后触发限流。先设规则 grade=1（THREAD）")
    @GetMapping("/flow/slow")
    @SentinelResource(value = "sentinel-lab-thread", blockHandler = "flowBlockHandler")
    public Result<Map<String, Object>> flowSlow() throws InterruptedException {
        totalReq.incrementAndGet();
        passReq.incrementAndGet();
        Thread.sleep(500); // 模拟慢接口
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", "PASS（慢 500ms）");
        r.put("pass", passReq.get());
        r.put("blocked", blockedReq.get());
        return Result.ok(r);
    }

    /** 设置线程数流控规则 */
    @Operation(summary = "【流控】设置线程数限流规则",
            description = "grade=1(THREAD)，同一时刻并发线程超过阈值则触发限流")
    @PostMapping("/flow/thread-rule")
    public Result<String> setThreadRule(
            @RequestParam(defaultValue = "sentinel-lab-thread") String resource,
            @RequestParam(defaultValue = "2") int maxThread) {
        FlowRule rule = new FlowRule();
        rule.setResource(resource);
        rule.setGrade(RuleConstant.FLOW_GRADE_THREAD); // 并发线程数模式
        rule.setCount(maxThread);
        FlowRuleManager.loadRules(Collections.singletonList(rule));
        log.info("[Sentinel-线程流控] resource={} maxThread={}", resource, maxThread);
        return Result.ok("线程数流控规则已设置：" + resource + " 最大并发=" + maxThread);
    }

    // ================================================================
    // ■ 二、熔断降级（DegradeRule）
    //
    // 三种熔断策略：
    //   SLOW_REQUEST_RATIO  — 慢调用比例（响应时间 > 阈值 的请求占比）
    //   ERROR_RATIO         — 异常比例（抛出异常的请求占比）
    //   ERROR_COUNT         — 异常数（统计时间窗口内异常数量）
    //
    // 状态机：CLOSED → (触发) → OPEN → (恢复时间到) → HALF_OPEN → (探测成功) → CLOSED
    // ================================================================

    /**
     * 设置慢调用熔断规则
     *
     * <p>当慢调用比例 ≥ slowRatio 时，开启熔断，持续 timeWindow 秒。
     */
    @Operation(summary = "【熔断】设置慢调用比例熔断规则",
            description = "slowMs=慢调用阈值(ms)，slowRatio=慢调用比例(0~1)，timeWindow=熔断持续秒数，minRequest=最小请求数")
    @PostMapping("/degrade/slow-rule")
    public Result<Map<String, Object>> setSlowRule(
            @RequestParam(defaultValue = "sentinel-lab-slow") String resource,
            @RequestParam(defaultValue = "200") int slowMs,
            @RequestParam(defaultValue = "0.5") double slowRatio,
            @RequestParam(defaultValue = "5") int timeWindow,
            @RequestParam(defaultValue = "5") int minRequest) {

        DegradeRule rule = new DegradeRule();
        rule.setResource(resource);
        rule.setGrade(RuleConstant.DEGRADE_GRADE_RT);   // 慢调用比例
        rule.setCount(slowMs);                           // 慢调用阈值（ms）
        rule.setSlowRatioThreshold(slowRatio);           // 触发比例
        rule.setTimeWindow(timeWindow);                  // 熔断持续时间（s）
        rule.setMinRequestAmount(minRequest);            // 最小统计请求数
        rule.setStatIntervalMs(1000);                    // 统计窗口 1s
        DegradeRuleManager.loadRules(Collections.singletonList(rule));

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("strategy", "慢调用比例熔断");
        r.put("slowMs", slowMs + "ms（超过此时间算慢调用）");
        r.put("slowRatio", slowRatio * 100 + "% 时触发熔断");
        r.put("timeWindow", timeWindow + "s（熔断持续时间）");
        r.put("tip", "去 /degrade/slow 接口压测，模拟慢响应触发熔断");
        return Result.ok(r);
    }

    /**
     * 设置异常比例熔断规则
     */
    @Operation(summary = "【熔断】设置异常比例熔断规则",
            description = "errorRatio=异常比例(0~1)，timeWindow=熔断持续秒数")
    @PostMapping("/degrade/error-rule")
    public Result<Map<String, Object>> setErrorRule(
            @RequestParam(defaultValue = "sentinel-lab-error") String resource,
            @RequestParam(defaultValue = "0.5") double errorRatio,
            @RequestParam(defaultValue = "5") int timeWindow,
            @RequestParam(defaultValue = "5") int minRequest) {

        DegradeRule rule = new DegradeRule();
        rule.setResource(resource);
        rule.setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_RATIO); // 异常比例
        rule.setCount(errorRatio);
        rule.setTimeWindow(timeWindow);
        rule.setMinRequestAmount(minRequest);
        rule.setStatIntervalMs(1000);
        DegradeRuleManager.loadRules(Collections.singletonList(rule));

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("strategy", "异常比例熔断");
        r.put("errorRatio", errorRatio * 100 + "% 时触发熔断");
        r.put("timeWindow", timeWindow + "s（熔断持续时间）");
        r.put("tip", "去 /degrade/error 接口压测，部分请求模拟抛异常");
        return Result.ok(r);
    }

    /**
     * 受慢调用熔断保护的接口（模拟慢响应）
     *
     * <p>slowPercent 控制多少比例的请求会变慢。
     */
    @Operation(summary = "【熔断】慢调用测试接口",
            description = "slowPercent(0~100)控制慢响应比例，触发熔断后返回降级响应")
    @GetMapping("/degrade/slow")
    @SentinelResource(value = "sentinel-lab-slow",
            blockHandler = "degradeBlockHandler",
            fallback = "degradeFallback")
    public Result<Map<String, Object>> degradeSlow(
            @RequestParam(defaultValue = "50") int slowPercent) throws InterruptedException {
        totalReq.incrementAndGet();
        if (Math.random() * 100 < slowPercent) {
            Thread.sleep(500); // 模拟慢响应 500ms
            passReq.incrementAndGet();
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("status", "SLOW_PASS（慢响应 500ms）");
            r.put("slowPercent", slowPercent + "%");
            return Result.ok(r);
        }
        passReq.incrementAndGet();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", "FAST_PASS");
        return Result.ok(r);
    }

    /**
     * 受异常比例熔断保护的接口（模拟抛异常）
     *
     * <p>errorPercent 控制多少比例的请求会抛出异常。
     */
    @Operation(summary = "【熔断】异常比例测试接口",
            description = "errorPercent(0~100)控制异常比例，触发熔断后返回降级响应")
    @GetMapping("/degrade/error")
    @SentinelResource(value = "sentinel-lab-error",
            blockHandler = "degradeBlockHandler",
            fallback = "degradeFallback",
            exceptionsToIgnore = {IllegalArgumentException.class})
    public Result<Map<String, Object>> degradeError(
            @RequestParam(defaultValue = "60") int errorPercent) {
        totalReq.incrementAndGet();
        if (Math.random() * 100 < errorPercent) {
            throw new RuntimeException("模拟业务异常（触发异常比例统计）");
        }
        passReq.incrementAndGet();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", "PASS");
        r.put("errorPercent", errorPercent + "%");
        return Result.ok(r);
    }

    // ================================================================
    // ■ 三、热点参数限流（ParamFlowRule）
    //
    // 对某个接口的特定参数值单独限流。
    // 场景：秒杀接口按商品ID限流（热门商品限 10QPS，普通商品限 100QPS）
    // ================================================================

    @Operation(summary = "【热点】设置热点参数限流规则",
            description = "paramIdx=参数下标(0=第一个)，qps=默认阈值，hotValue=特殊值，hotQps=特殊阈值\n" +
                    "例：goods:1001 限5QPS，其他goods限100QPS")
    @PostMapping("/hotspot/rule")
    public Result<Map<String, Object>> setHotspotRule(
            @RequestParam(defaultValue = "sentinel-lab-hotspot") String resource,
            @RequestParam(defaultValue = "0") int paramIdx,
            @RequestParam(defaultValue = "10") int qps,
            @RequestParam(defaultValue = "goods:1001") String hotValue,
            @RequestParam(defaultValue = "2") int hotQps) {

        ParamFlowRule rule = new ParamFlowRule(resource);
        rule.setParamIdx(paramIdx);    // 对第 paramIdx 个参数限流
        rule.setCount(qps);            // 默认 QPS 阈值

        // 特例：对 hotValue 这个参数值单独限更低的 QPS
        ParamFlowItem item = new ParamFlowItem()
                .setClassType(String.class.getName())
                .setObject(hotValue)
                .setCount(hotQps);
        rule.setParamFlowItemList(Collections.singletonList(item));
        ParamFlowRuleManager.loadRules(Collections.singletonList(rule));

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("resource", resource);
        r.put("默认QPS", qps);
        r.put("热点值", hotValue + " → QPS 阈值=" + hotQps + "（更严格）");
        r.put("tip", "调用 /hotspot/pass?goodsId=goods:1001 和 goodsId=goods:9999 观察不同限流效果");
        return Result.ok(r);
    }

    @Operation(summary = "【热点】受热点限流保护的接口",
            description = "goodsId=goods:1001 会触发更严格的限流（先设置热点规则）")
    @GetMapping("/hotspot/pass")
    @SentinelResource(value = "sentinel-lab-hotspot", blockHandler = "hotspotBlockHandler")
    public Result<Map<String, Object>> hotspotPass(
            @RequestParam(defaultValue = "goods:9999") String goodsId) {
        totalReq.incrementAndGet();
        passReq.incrementAndGet();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", "PASS");
        r.put("goodsId", goodsId);
        r.put("pass", passReq.get());
        r.put("blocked", blockedReq.get());
        return Result.ok(r);
    }

    // ================================================================
    // ■ 四、系统规则（SystemRule）
    //
    // 全局级别的兜底保护，当系统指标超阈值时拒绝所有入口流量。
    // 适合：JVM OOM 前的保护、CPU 飙升时的自保
    // ================================================================

    @Operation(summary = "【系统】设置系统保护规则",
            description = "maxQps=全局QPS上限，maxThread=最大线程，maxLoad=Load(仅Linux)，maxCpuUsage=CPU使用率(0~1)")
    @PostMapping("/system/rule")
    public Result<Map<String, Object>> setSystemRule(
            @RequestParam(defaultValue = "100") double maxQps,
            @RequestParam(defaultValue = "50") int maxThread,
            @RequestParam(defaultValue = "-1") double maxLoad,
            @RequestParam(defaultValue = "-1") double maxCpuUsage) {

        List<SystemRule> rules = new ArrayList<>();

        SystemRule qpsRule = new SystemRule();
        qpsRule.setQps(maxQps);
        rules.add(qpsRule);

        SystemRule threadRule = new SystemRule();
        threadRule.setMaxThread(maxThread);
        rules.add(threadRule);

        if (maxLoad > 0) {
            SystemRule loadRule = new SystemRule();
            loadRule.setHighestSystemLoad(maxLoad);
            rules.add(loadRule);
        }
        if (maxCpuUsage > 0) {
            SystemRule cpuRule = new SystemRule();
            cpuRule.setHighestCpuUsage(maxCpuUsage);
            rules.add(cpuRule);
        }

        SystemRuleManager.loadRules(rules);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("maxQps", maxQps + " QPS 全局上限");
        r.put("maxThread", maxThread + " 线程全局上限");
        if (maxLoad > 0)     r.put("maxLoad", maxLoad + "（仅 Linux 生效）");
        if (maxCpuUsage > 0) r.put("maxCpuUsage", maxCpuUsage * 100 + "%");
        r.put("tip", "系统规则是全局兜底，作用于所有入口流量");
        return Result.ok(r);
    }

    // ================================================================
    // ■ 五、统计面板 + 规则查询
    // ================================================================

    @Operation(summary = "查看当前请求统计")
    @GetMapping("/stats")
    public Result<Map<String, Object>> stats() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("total",   totalReq.get());
        r.put("pass",    passReq.get());
        r.put("blocked", blockedReq.get());
        r.put("degraded",degradedReq.get());
        long total = totalReq.get();
        r.put("blockRate", total > 0 ? String.format("%.1f%%", blockedReq.get() * 100.0 / total) : "0%");
        return Result.ok(r);
    }

    @Operation(summary = "重置统计计数")
    @PostMapping("/stats/reset")
    public Result<String> resetStats() {
        totalReq.set(0); passReq.set(0); blockedReq.set(0); degradedReq.set(0);
        return Result.ok("统计已重置");
    }

    @Operation(summary = "查看当前生效的所有规则")
    @GetMapping("/rules")
    public Result<Map<String, Object>> rules() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("flowRules",      FlowRuleManager.getRules());
        r.put("degradeRules",   DegradeRuleManager.getRules());
        r.put("hotspotRules",   ParamFlowRuleManager.getRules());
        r.put("systemRules",    SystemRuleManager.getRules());
        return Result.ok(r);
    }

    @Operation(summary = "清除所有规则（恢复不限流状态）")
    @PostMapping("/rules/clear")
    public Result<String> clearRules() {
        FlowRuleManager.loadRules(new ArrayList<>());
        DegradeRuleManager.loadRules(new ArrayList<>());
        ParamFlowRuleManager.loadRules(new ArrayList<>());
        SystemRuleManager.loadRules(new ArrayList<>());
        return Result.ok("所有规则已清除");
    }

    @Operation(summary = "Sentinel 概念速查")
    @GetMapping("/concepts")
    public Result<Map<String, Object>> concepts() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("流控规则 FlowRule", Map.of(
            "FLOW_GRADE_QPS",    "每秒请求数限制（最常用）",
            "FLOW_GRADE_THREAD", "并发线程数限制（适合慢接口防积压）",
            "CONTROL_BEHAVIOR_DEFAULT",      "快速失败（直接抛 FlowException）",
            "CONTROL_BEHAVIOR_WARM_UP",      "预热模式（冷启动逐步升到阈值）",
            "CONTROL_BEHAVIOR_RATE_LIMITER", "匀速排队（漏桶算法，超时才拒绝）"
        ));
        r.put("熔断规则 DegradeRule", Map.of(
            "DEGRADE_GRADE_RT",               "慢调用比例（响应>阈值ms的占比超过ratio触发）",
            "DEGRADE_GRADE_EXCEPTION_RATIO",  "异常比例（异常请求占比超过阈值触发）",
            "DEGRADE_GRADE_EXCEPTION_COUNT",  "异常数（统计窗口内异常数超过阈值触发）",
            "熔断状态机",                     "CLOSED → OPEN → HALF_OPEN → CLOSED"
        ));
        r.put("热点参数 ParamFlowRule", Map.of(
            "用途",     "对同一接口的不同参数值设置不同 QPS 阈值",
            "场景",     "秒杀接口：热门商品限10QPS，普通商品限100QPS",
            "paramIdx", "参数下标，0=第一个参数"
        ));
        r.put("系统规则 SystemRule", Map.of(
            "用途",        "全局兜底，防止系统整体过载",
            "QPS",         "入口总 QPS 上限",
            "THREAD",      "入口总并发线程数上限",
            "LOAD",        "系统 Load1 上限（仅 Linux）",
            "CPU_USAGE",   "CPU 使用率上限（0~1）"
        ));
        return Result.ok(r);
    }

    // ================================================================
    // BlockHandler（限流处理）/ Fallback（熔断降级处理）
    // 必须和原方法同类、同参数 + BlockException/Throwable
    // ================================================================

    public Result<Map<String, Object>> flowBlockHandler(String userId, BlockException ex) {
        blockedReq.incrementAndGet();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", "BLOCKED");
        r.put("rule",   "FlowException: " + ex.getClass().getSimpleName());
        r.put("userId", userId);
        r.put("pass",   passReq.get());
        r.put("blocked",blockedReq.get());
        log.warn("[限流] userId={} rule={}", userId, ex.getClass().getSimpleName());
        return Result.fail(429, "请求被限流：" + ex.getMessage());
    }

    public Result<Map<String, Object>> degradeBlockHandler(int pct, BlockException ex) {
        blockedReq.incrementAndGet();
        log.warn("[熔断-限流拦截] pct={} rule={}", pct, ex.getClass().getSimpleName());
        return Result.fail(429, "熔断中，服务暂不可用");
    }

    public Result<Map<String, Object>> degradeFallback(int pct, Throwable t) {
        degradedReq.incrementAndGet();
        log.warn("[熔断-业务异常降级] pct={} err={}", pct, t.getMessage());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status",   "DEGRADED");
        r.put("fallback", "业务异常触发降级，返回兜底数据");
        r.put("degraded", degradedReq.get());
        return Result.ok(r);
    }

    public Result<Map<String, Object>> hotspotBlockHandler(String goodsId, BlockException ex) {
        blockedReq.incrementAndGet();
        log.warn("[热点限流] goodsId={} rule={}", goodsId, ex.getClass().getSimpleName());
        return Result.fail(429, "热点限流：" + goodsId);
    }
}
