package com.mall.test.canal;

import com.mall.common.constant.RedisKeys;
import com.mall.common.exception.BizException;
import com.mall.common.redis.RedisClient;
import com.mall.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Canal 练习：本模块只改 DB、订 MQ 删 Redis；不直连 Canal Server。
 * <p>
 * 触发：先 seed-cache，再 update-goods，轮询 cache / events。
 */
@Tag(name = "Canal练习", description = "改 goods/user → 官方 Canal 直出 MQ → 本模块删 Redis")
@RestController
@RequestMapping("/test/canal/lab")
@RequiredArgsConstructor
public class CanalLabController {

    private final JdbcTemplate jdbc;
    private final RedisClient redis;
    private final CanalLabEventStore store;

    @Operation(summary = "架构说明 + 依赖进程")
    @GetMapping("/overview")
    public Result<Map<String, Object>> overview() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("decoupled", true);
        r.put("pipeline", List.of(
                "mall-test UPDATE mall.goods / mall.user",
                "MySQL binlog",
                "Docker canal-server（serverMode=rocketmq）直出 canal-binlog",
                "mall-test 消费者 mall-test-canal-lab-group DEL Redis"
        ));
        r.put("not_in_this_module", "不必启动 CanalApplication；官方 server 已发 MQ");
        r.put("need", List.of(
                "docker compose --profile core --profile mq --profile canal up -d"
        ));
        r.put("page", "/canal-lab.html");
        return Result.ok(r);
    }

    @Operation(summary = "查库中商品")
    @GetMapping("/goods")
    public Result<Map<String, Object>> goods(@RequestParam(defaultValue = "1") long goodsId) {
        return Result.ok(loadGoods(goodsId));
    }

    @Operation(summary = "写入演示缓存 goods:detail 或 user:info")
    @PostMapping("/seed-cache")
    public Result<Map<String, Object>> seedCache(
            @RequestParam(defaultValue = "goods") String kind,
            @RequestParam(defaultValue = "1") long id) {
        String key;
        String json;
        if ("user".equalsIgnoreCase(kind)) {
            Map<String, Object> row = loadUser(id);
            key = RedisKeys.userInfo(id);
            json = "{\"id\":" + id + ",\"username\":\"" + row.get("username") + "\",\"from\":\"canal-lab\"}";
        } else {
            Map<String, Object> row = loadGoods(id);
            key = RedisKeys.goodsDetail(id);
            json = "{\"id\":" + id + ",\"name\":\"" + row.get("name") + "\",\"from\":\"canal-lab\"}";
        }
        redis.set(key, json, Duration.ofMinutes(30));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("key", key);
        r.put("value", json);
        r.put("hint", "再调用 update-goods 或 update-user，几秒后 GET /cache");
        return Result.ok(r);
    }

    @Operation(summary = "看缓存是否还在")
    @GetMapping("/cache")
    public Result<Map<String, Object>> cache(
            @RequestParam(defaultValue = "goods") String kind,
            @RequestParam(defaultValue = "1") long id) {
        String key = "user".equalsIgnoreCase(kind) ? RedisKeys.userInfo(id) : RedisKeys.goodsDetail(id);
        String val = redis.get(key);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("key", key);
        r.put("exists", val != null);
        r.put("value", val == null ? "(nil)" : val);
        return Result.ok(r);
    }

    @Operation(summary = "UPDATE mall.goods，只写库不碰 Redis（让 Canal 链路删缓存）")
    @PostMapping("/update-goods")
    public Result<Map<String, Object>> updateGoods(
            @RequestParam(defaultValue = "1") long goodsId,
            @RequestParam(defaultValue = "canal-lab") String name) {
        String newName = name + "-" + (System.currentTimeMillis() % 100000);
        int rows = jdbc.update("UPDATE goods SET name=? WHERE id=? AND is_deleted=0", newName, goodsId);
        if (rows == 0) {
            throw new BizException("商品不存在 id=" + goodsId);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("updated", true);
        r.put("goodsId", goodsId);
        r.put("name", newName);
        r.put("wrote_redis", false);
        r.put("next", "等 1~3s 看 GET /cache?kind=goods 与 GET /events");
        return Result.ok(r);
    }

    @Operation(summary = "查库中用户")
    @GetMapping("/user")
    public Result<Map<String, Object>> user(@RequestParam(defaultValue = "10001") long userId) {
        return Result.ok(loadUser(userId));
    }

    @Operation(summary = "UPDATE mall.user.version（只写库，触发 binlog）")
    @PostMapping("/update-user")
    public Result<Map<String, Object>> updateUser(@RequestParam(defaultValue = "10001") long userId) {
        int rows = jdbc.update("UPDATE `user` SET version=version+1 WHERE id=? AND is_deleted=0", userId);
        if (rows == 0) {
            throw new BizException("用户不存在 id=" + userId);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("updated", true);
        r.put("userId", userId);
        r.put("wrote_redis", false);
        r.put("next", "等 1~3s 看 GET /cache?kind=user&id=" + userId);
        return Result.ok(r);
    }

    @Operation(summary = "本模块消费者收到的删缓存事件")
    @GetMapping("/events")
    public Result<List<CanalLabEventStore.Event>> events() {
        return Result.ok(store.list());
    }

    @Operation(summary = "清空本模块事件缓冲")
    @PostMapping("/events/clear")
    public Result<String> clearEvents() {
        store.clear();
        return Result.ok("已清空");
    }

    private Map<String, Object> loadGoods(long goodsId) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT id, name, price, stock FROM goods WHERE id=? AND is_deleted=0", goodsId);
        if (list.isEmpty()) {
            throw new BizException("商品不存在 id=" + goodsId);
        }
        return list.getFirst();
    }

    private Map<String, Object> loadUser(long userId) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT id, username, phone, status, version FROM `user` WHERE id=? AND is_deleted=0", userId);
        if (list.isEmpty()) {
            throw new BizException("用户不存在 id=" + userId);
        }
        return list.getFirst();
    }
}
