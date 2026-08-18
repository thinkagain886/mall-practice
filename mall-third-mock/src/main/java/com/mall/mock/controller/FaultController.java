package com.mall.mock.controller;

import com.mall.common.result.Result;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Random;
import java.util.concurrent.TimeUnit;

@Tag(name = "故障模拟")
@RestController
@RequestMapping("/mock/fault")
public class FaultController {
    private final Random random = new Random();

    @GetMapping("/slow-response")
    public Result<String> slow(@RequestParam(defaultValue = "5") int seconds) throws InterruptedException {
        TimeUnit.SECONDS.sleep(seconds);
        return Result.ok("slept-" + seconds);
    }

    @GetMapping("/random-error")
    public Result<String> randomError(@RequestParam(defaultValue = "0.5") double rate) {
        if (random.nextDouble() < rate) {
            throw new RuntimeException("random-error");
        }
        return Result.ok("ok");
    }

    @GetMapping("/connection-reset")
    public void reset() {
        throw new org.springframework.web.context.request.async.AsyncRequestTimeoutException();
    }
}
