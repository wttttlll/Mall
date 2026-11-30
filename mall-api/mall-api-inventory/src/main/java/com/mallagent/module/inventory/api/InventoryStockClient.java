package com.mallagent.module.inventory.api;

import com.mallagent.module.inventory.api.dto.InventoryOperationSnapshot;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockRestoreCommand;
import com.mallagent.module.inventory.api.dto.StockSnapshot;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.Collection;
import java.util.List;

@FeignClient(name = "mall-inventory", contextId = "inventoryStockClient", path = "/internal/inventory")
public interface InventoryStockClient {

    @PostMapping("/reservations")
    InventoryOperationSnapshot reserve(@RequestBody StockCommand command,
                                        @RequestHeader(value = "X-Phase5-Failpoint", required = false)
                                        String failpoint);

    @PostMapping("/confirmations")
    InventoryOperationSnapshot confirm(@RequestBody StockCommand command);

    @PostMapping("/releases")
    InventoryOperationSnapshot release(@RequestBody StockCommand command);

    @PostMapping("/restorations")
    InventoryOperationSnapshot restore(@RequestBody StockRestoreCommand command);

    @PostMapping("/stocks/batch")
    List<StockSnapshot> findStocks(@RequestBody Collection<Long> skuIds);

    @GetMapping("/operations/{operationType}/{bizNo}")
    InventoryOperationSnapshot operation(@PathVariable("operationType") String operationType,
                                         @PathVariable("bizNo") String bizNo);
}
