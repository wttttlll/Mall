package com.mallagent.module.inventory.api.dto;

import java.time.Instant;
import java.util.List;

/**
 * 库存命令事件。eventId 用于消费幂等；bizNo 是库存业务操作 ID。
 */
public record InventoryCommandEvent(
        String eventId,
        String eventType,
        String bizNo,
        String refBizNo,
        List<StockItem> items,
        String traceId,
        Instant occurredAt,
        int version
) {
    public InventoryCommandEvent {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
