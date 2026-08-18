package com.mall.mock.controller;

import com.mall.common.result.Result;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

@Tag(name = "Mock短信")
@RestController
@RequestMapping("/mock/sms")
public class MockSmsController {
    private final List<Map<String, String>> logs = new CopyOnWriteArrayList<>();

    @PostMapping("/send")
    public Result<String> send(@RequestBody Map<String, String> body) {
        String msgId = UUID.randomUUID().toString();
        logs.add(Map.of("msgId", msgId, "phone", String.valueOf(body.get("phone")), "content", String.valueOf(body.get("content"))));
        return Result.ok(msgId);
    }

    @GetMapping("/logs")
    public Result<List<Map<String, String>>> logs() {
        return Result.ok(new ArrayList<>(logs));
    }

    @DeleteMapping("/logs")
    public Result<Void> clear() {
        logs.clear();
        return Result.ok();
    }
}
