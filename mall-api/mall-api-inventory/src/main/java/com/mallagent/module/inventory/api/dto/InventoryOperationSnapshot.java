package com.mallagent.module.inventory.api.dto;

import java.time.LocalDateTime;

public record InventoryOperationSnapshot(
        String operationId,
        String operationType,
        String bizNo,
        String refBizNo,
        String status,
        String lastError,
        LocalDateTime updatedAt
) {
}
