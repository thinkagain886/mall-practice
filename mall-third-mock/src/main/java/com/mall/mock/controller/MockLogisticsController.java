package com.mall.mock.controller;

import com.mall.common.result.Result;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Tag(name = "Mock物流")
@RestController
@RequestMapping("/mock/logistics")
public class MockLogisticsController {
    private final Random random = new Random();
    private static final String[] COMPANIES = {"顺丰", "韵达", "中通"};

    @PostMapping("/ship")
    public Result<Map<String, Object>> ship(@RequestBody Map<String, Object> body) {
        if (random.nextDouble() < 0.15) {
            throw new RuntimeException("logistics random fail");
        }
        String company = COMPANIES[random.nextInt(COMPANIES.length)];
        return Result.ok(Map.of(
                "trackingNo", "TR" + UUID.randomUUID().toString().substring(0, 8),
                "company", company,
                "estimatedDays", 2 + random.nextInt(3)
        ));
    }

    @GetMapping("/track/{trackingNo}")
    public Result<List<String>> track(@PathVariable String trackingNo) {
        return Result.ok(List.of("已揽收", "运输中 " + trackingNo, "派送中"));
    }

    @GetMapping("/slow")
    public Result<String> slow() throws InterruptedException {
        TimeUnit.SECONDS.sleep(2 + random.nextInt(7));
        return Result.ok("slow-ok");
    }
}
