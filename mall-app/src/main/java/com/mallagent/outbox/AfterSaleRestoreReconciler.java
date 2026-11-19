package com.mallagent.outbox;

import com.mallagent.module.aftersale.mapper.AfterSaleOrderMapper;
import com.mallagent.module.inventory.api.InventoryStockClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 售后库存回补状态对账：防止退款已完成但库存回补长期不可见。
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class AfterSaleRestoreReconciler {

    private final AfterSaleOrderMapper afterSaleOrderMapper;
    private final InventoryStockClient inventoryStockClient;

    @Scheduled(fixedDelayString = "${mallagent.aftersale.restore-reconcile-interval-ms:2000}")
    public void reconcile() {
        for (String afterSaleNo : afterSaleOrderMapper.selectPendingRestore(100)) {
            try {
                String status = inventoryStockClient.operation("RESTORE", afterSaleNo).status();
                if ("RESTORED".equals(status)) {
                    afterSaleOrderMapper.updateInventoryStatus(afterSaleNo, "RESTORED", null, 0, null);
                }
            } catch (Exception ex) {
                log.warn("售后库存回补状态查询失败 afterSaleNo={}", afterSaleNo, ex);
                afterSaleOrderMapper.updateInventoryStatus(afterSaleNo, "PENDING_RESTORE",
                        truncate(ex.getMessage()), 1, LocalDateTime.now().plusSeconds(30));
            }
        }
    }

    private String truncate(String value) {
        if (value == null) {
            return "inventory restore unavailable";
        }
        return value.length() <= 500 ? value : value.substring(0, 500);
    }
}
