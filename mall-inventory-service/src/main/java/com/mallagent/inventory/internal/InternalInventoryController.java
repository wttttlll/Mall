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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;
import java.util.List;

@RestController
@RequestMapping("/internal/inventory")
public class InternalInventoryController {

    private final InventoryCommandService commandService;
    private final InventoryService inventoryService;

    public InternalInventoryController(InventoryCommandService commandService,
                                       InventoryService inventoryService) {
        this.commandService = commandService;
        this.inventoryService = inventoryService;
    }

    @PostMapping("/reservations")
    public InventoryOperationView reserve(@RequestBody StockCommand command) {
        return commandService.reserve(command);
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
