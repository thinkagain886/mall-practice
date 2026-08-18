package com.mall.test.canal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/**
 * Canal Server 投递到 MQ 的扁平 JSON 消息体。
 *
 * <p>Canal 监听 MySQL binlog，将数据变更（INSERT/UPDATE/DELETE）推送到 MQ，
 * 消费者解析此消息后同步缓存、搜索引擎等。
 *
 * <p>对应 Canal 配置 {@code canal.mq.flatMessage=true} 时的消息格式。
 *
 * <p>示例 JSON：
 * <pre>{@code
 * {
 *   "database": "mall_order",
 *   "table": "order",
 *   "type": "UPDATE",
 *   "isDdl": false,
 *   "data": [{"id": "123", "status": "PAID"}],
 *   "old": [{"status": "CREATED"}]
 * }
 * }</pre>
 *
 * <p>注意：这是 Canal 官方直出 MQ 的消息体，不是 mall-canal 模块的 {@code CacheDeleteMsg}。
 */
@JsonIgnoreProperties(ignoreUnknown = true)  // 忽略 JSON 中未定义的字段，兼容 Canal 版本升级
public record CanalFlatMessage(
        String database,                    // 数据库名，如 "mall_order"
        String table,                       // 表名，如 "order"
        String type,                        // 操作类型：INSERT / UPDATE / DELETE
        Boolean isDdl,                      // 是否 DDL 语句（如 ALTER TABLE、DROP TABLE）
        List<Map<String, String>> data,     // 变更后的数据（INSERT/UPDATE 有值；DELETE 可能为空）
        List<Map<String, String>> old       // 变更前的数据（UPDATE 有值；DELETE 有的版本只在这里）
) {

    /**
     * 提取主键 ID。
     *
     * <p>INSERT/UPDATE 从 data 里取；DELETE 有的版本只在 old 里。
     * 兼容不同 Canal 版本和不同操作类型。
     *
     * @return 主键 ID，取不到返回 null
     */
    public String extractPk() {
        String id = firstCol(data, "id");   // 优先从 data 取
        if (id == null || id.isBlank()) {
            id = firstCol(old, "id");       // data 取不到，从 old 取
        }
        return id;
    }

    /**
     * 取第一行数据的指定列。
     *
     * @param rows 行数据列表（data 或 old）
     * @param col  列名，如 "id"
     * @return 列值，取不到返回 null
     */
    private static String firstCol(List<Map<String, String>> rows, String col) {
        if (rows == null || rows.isEmpty() || rows.getFirst() == null) {
            return null;
        }
        return rows.getFirst().get(col);
    }
}
