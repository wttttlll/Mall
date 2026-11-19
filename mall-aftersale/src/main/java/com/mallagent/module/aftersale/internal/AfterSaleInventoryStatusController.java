package com.mallagent.module.aftersale.internal;

import com.mallagent.module.aftersale.entity.AfterSaleOrder;
import com.mallagent.module.aftersale.mapper.AfterSaleOrderMapper;
import com.mallagent.module.inventory.api.InventoryStockClient;
import com.mallagent.module.inventory.api.dto.InventoryOperationSnapshot;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/after-sales")
public class AfterSaleInventoryStatusController {

    private final AfterSaleOrderMapper afterSaleOrderMapper;
    private final InventoryStockClient inventoryStockClient;

    public AfterSaleInventoryStatusController(AfterSaleOrderMapper afterSaleOrderMapper,
                                              InventoryStockClient inventoryStockClient) {
        this.afterSaleOrderMapper = afterSaleOrderMapper;
        this.inventoryStockClient = inventoryStockClient;
    }

    @GetMapping("/{afterSaleNo}/inventory-status")
    public ResponseEntity<AfterSaleInventoryStatusView> status(@PathVariable String afterSaleNo) {
        AfterSaleOrder afterSale = afterSaleOrderMapper.selectByAfterSaleNo(afterSaleNo);
        if (afterSale == null) {
            return ResponseEntity.notFound().build();
        }
        InventoryOperationSnapshot operation = null;
        try {
            operation = inventoryStockClient.operation("RESTORE", afterSaleNo);
        } catch (Exception ignored) {
        }
        return ResponseEntity.ok(new AfterSaleInventoryStatusView(
                afterSale.getAfterSaleNo(), afterSale.getOrderNo(), afterSale.getStatus(),
                afterSale.getInventoryStatus(), afterSale.getInventoryError(),
                afterSale.getInventoryRetryCount(), afterSale.getInventoryNextRetryAt(),
                operation == null ? null : operation.operationId(),
                operation == null ? null : operation.status(),
                operation == null ? null : operation.lastError()));
    }

    public record AfterSaleInventoryStatusView(
            String afterSaleNo, String orderNo, String afterSaleStatus, String inventoryStatus,
            String inventoryError, Integer retryCount, java.time.LocalDateTime nextRetryAt,
            String inventoryOperationId, String inventoryOperationStatus,
            String inventoryOperationError) {
    }
}
