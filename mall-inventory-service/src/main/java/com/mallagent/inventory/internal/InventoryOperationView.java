package com.mallagent.inventory.internal;

import java.time.LocalDateTime;

public record InventoryOperationView(
        String operationId,
        String operationType,
        String bizNo,
        String refBizNo,
        String status,
        String lastError,
        LocalDateTime updatedAt
) {
    public static InventoryOperationView of(InventoryOperation operation) {
        return new InventoryOperationView(
                operation.getOperationId(),
                operation.getOperationType(),
                operation.getBizNo(),
                operation.getRefBizNo(),
                operation.getStatus(),
                operation.getLastError(),
                operation.getUpdatedAt()
        );
    }
}
