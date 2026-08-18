package com.mall.payment.controller;

import com.mall.common.constant.HeaderConstants;
import com.mall.common.result.Result;
import com.mall.payment.config.WxPayProperties;
import com.mall.payment.dto.CreatePayRequest;
import com.mall.payment.dto.PayVO;
import com.mall.payment.service.PayNotifyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Tag(name = "支付")
@RestController
@RequestMapping("/pay")
@RequiredArgsConstructor
public class PayController {
    private final PayNotifyService payNotifyService;
    private final WxPayProperties wxPayProperties;
    private final RestClient restClient;

    @Operation(summary = "创建支付单")
    @PostMapping("/create")
    public Result<PayVO> create(@Valid @RequestBody CreatePayRequest request,
                                @RequestHeader(HeaderConstants.USER_ID) Long userId) {
        return Result.ok(payNotifyService.create(userId, request));
    }

    @Operation(summary = "支付状态")
    @GetMapping("/status/{payNo}")
    public Result<PayVO> status(@PathVariable String payNo) {
        return Result.ok(payNotifyService.status(payNo));
    }

    @Operation(summary = "微信回调白名单")
    @PostMapping("/notify/wx")
    public Map<String, String> notify(@RequestBody Map<String, Object> body) {
        payNotifyService.handleNotify(body);
        return Map.of("code", "SUCCESS");
    }

    @Operation(summary = "触发 mock 回调")
    @PostMapping("/simulate/notify")
    public Result<Void> simulate(@RequestParam String payNo) {
        restClient.post()
                .uri(wxPayProperties.getMockBaseUrl() + "/mock/wxpay/simulate/notify?payNo={payNo}&notifyUrl={url}",
                        payNo, wxPayProperties.getNotifyUrl())
                .retrieve()
                .toBodilessEntity();
        return Result.ok();
    }
}
