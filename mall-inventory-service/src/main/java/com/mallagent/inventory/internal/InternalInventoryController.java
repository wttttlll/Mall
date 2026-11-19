package com.mallagent.inventory.internal;

import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockItem;
import com.mallagent.module.inventory.api.dto.StockRestoreCommand;
import com.mallagent.module.inventory.api.dto.StockSnapshot;
import com.mallagent.module.inventory.service.InventoryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;
import java.util.List;

@RestController
@RequestMapping("/internal/inventory")
public class InternalInventoryController {

    @Value("${MALLAGENT_TEST_FAILPOINTS_ENABLED:false}")
    private boolean testFailpointsEnabled;

    private final InventoryCommandService commandService;
    private final InventoryService inventoryService;

    public InternalInventoryController(InventoryCommandService commandService,
                                       InventoryService inventoryService) {
        this.commandService = commandService;
        this.inventoryService = inventoryService;
    }

    @PostMapping("/reservations")
    public InventoryOperationView reserve(@RequestBody StockCommand command,
                                          @RequestHeader(value = "X-Phase5-Failpoint", required = false)
                                          String failpoint) {
        InventoryOperationView view = commandService.reserve(command);
        if (testFailpointsEnabled && "RESERVE_COMMIT_DROP".equals(failpoint)) {
            // 事务已提交，故意在响应阶段失败，模拟调用方未收到成功响应。
            throw new IllegalStateException("phase5.1 failpoint: reserve committed, response dropped");
        }
        return view;
    }

    @PostMapping("/confirmations")
    public InventoryOperationView confirm(@RequestBody StockCommand command) {
        return commandService.confirm(command);
    }

    @PostMapping("/releases")
    public InventoryOperationView release(@RequestBody StockCommand command) {
        return commandService.release(command);
    }

    @PostMapping("/restorations")
    public InventoryOperationView restore(@RequestBody StockRestoreCommand command) {
        return commandService.restore(command);
    }

    @GetMapping("/operations/{operationType}/{bizNo}")
    public InventoryOperationView status(@PathVariable String operationType,
                                         @PathVariable String bizNo) {
        return commandService.status(operationType, bizNo);
    }

    @PostMapping("/stocks/batch")
    public List<StockSnapshot> findStocks(@RequestBody Collection<Long> skuIds) {
        return inventoryService.findStocks(skuIds);
    }

    @GetMapping("/stocks/{skuId}")
    public StockSnapshot findStock(@PathVariable Long skuId) {
        List<StockSnapshot> snapshots = inventoryService.findStocks(List.of(skuId));
        return snapshots.isEmpty()
                ? new StockSnapshot(skuId, 0, 0, false)
                : snapshots.get(0);
    }
}
