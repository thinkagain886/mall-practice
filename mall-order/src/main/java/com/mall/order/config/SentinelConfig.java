package com.mall.order.config;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.csp.sentinel.slots.system.SystemRule;
import com.alibaba.csp.sentinel.slots.system.SystemRuleManager;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

@Configuration
public class SentinelConfig {
    public static final String SECKILL_RESOURCE = "seckill:order";

    @PostConstruct
    public void init() {
        List<FlowRule> flowRules = new ArrayList<>();
        FlowRule flow = new FlowRule(SECKILL_RESOURCE);
        flow.setCount(50);
        flow.setGrade(RuleConstant.FLOW_GRADE_QPS);
        flowRules.add(flow);
        FlowRuleManager.loadRules(flowRules);

        List<DegradeRule> degradeRules = new ArrayList<>();
        DegradeRule degrade = new DegradeRule(SECKILL_RESOURCE);
        degrade.setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_RATIO);
        degrade.setCount(0.5);
        degrade.setTimeWindow(10);
        degrade.setMinRequestAmount(10);
        degrade.setStatIntervalMs(1000);
        degradeRules.add(degrade);
        DegradeRuleManager.loadRules(degradeRules);

        List<SystemRule> systemRules = new ArrayList<>();
        SystemRule system = new SystemRule();
        system.setHighestSystemLoad(-1);
        system.setHighestCpuUsage(0.8);
        systemRules.add(system);
        SystemRuleManager.loadRules(systemRules);
    }
}
