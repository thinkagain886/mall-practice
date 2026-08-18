package com.mall.mock.controller;

import com.mall.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Tag(name = "Mock微信支付")
@RestController
@RequestMapping("/mock/wxpay")
public class MockWxPayController {
    private final Random random = new Random();
    private final AtomicInteger calls = new AtomicInteger();
    private final Map<String, String> trades = new ConcurrentHashMap<>();
    private final RestClient restClient = RestClient.create();

    @Operation(summary = "Native下单，10%失败 5%慢响应")
    @PostMapping("/transactions/native")
    public Map<String, Object> nativePay(@RequestBody Map<String, Object> body) {
        calls.incrementAndGet();
        double r = random.nextDouble();
        if (r < 0.05) {
            try {
                TimeUnit.SECONDS.sleep(3);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (r > 0.90) {
            throw new RuntimeException("mock wxpay random fail");
        }
        String outTradeNo = String.valueOf(body.getOrDefault("out_trade_no", "unknown"));
        trades.put(outTradeNo, "NOTPAY");
        return Map.of("code_url", "weixin://wxpay/bizpayurl?payno=" + outTradeNo);
    }

    @Operation(summary = "模拟微信回调到业务 notifyUrl")
    @PostMapping("/simulate/notify")
    public Result<Void> simulate(@RequestParam String payNo,
                                 @RequestParam String notifyUrl,
                                 @RequestParam(defaultValue = "SUCCESS") String tradeState) {
        trades.put(payNo, tradeState);
        Map<String, Object> payload = Map.of(
                "out_trade_no", payNo,
                "trade_state", tradeState,
                "transaction_id", "wx-mock-" + payNo
        );
        restClient.post().uri(notifyUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Wechatpay-Timestamp", String.valueOf(System.currentTimeMillis() / 1000))
                .body(payload)
                .retrieve()
                .toBodilessEntity();
        log.info("mock notify sent payNo={} url={}", payNo, notifyUrl);
        return Result.ok();
    }

    @GetMapping("/transactions/out-trade-no/{outTradeNo}")
    public Map<String, Object> query(@PathVariable String outTradeNo) {
        return Map.of("out_trade_no", outTradeNo, "trade_state", trades.getOrDefault(outTradeNo, "SUCCESS"));
    }

    @PostMapping("/refund/domestic/refunds")
    public Map<String, Object> refund(@RequestBody Map<String, Object> body) {
        return Map.of("status", "SUCCESS", "out_refund_no", body.get("out_refund_no"));
    }

    @GetMapping("/calls")
    public Result<Integer> calls() {
        return Result.ok(calls.get());
    }
}
