package com.mallagent.inventory.internal;

import com.mallagent.common.exception.BusinessException;
import com.mallagent.module.inventory.api.dto.StockCommand;
import com.mallagent.module.inventory.api.dto.StockItem;
import com.mallagent.module.inventory.api.dto.StockRestoreCommand;
import com.mallagent.module.inventory.error.InventoryErrorCode;
import com.mallagent.module.inventory.mapper.StockFlowMapper;
import com.mallagent.module.inventory.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * 库存业务状态机：Reserve/Confirm/Release/Restore + 幂等哈希。
 */
@Service
@RequiredArgsConstructor
public class InventoryCommandService {

    private static final String ORDER = "ORDER";
    private static final String RESTORE = "RESTORE";
    private static final String RESERVED = "RESERVED";
    private static final String CONFIRMED = "CONFIRMED";
    private static final String RELEASED = "RELEASED";
    private static final String RESTORED = "RESTORED";

    private final InventoryService inventoryService;
    private final InventoryOperationMapper operationMapper;
    private final StockFlowMapper stockFlowMapper;

    @Transactional(rollbackFor = Exception.class)
    public InventoryOperationView reserve(StockCommand command) {
        String hash = orderHash(command);
        InventoryOperation existing = operationMapper.selectForUpdate(ORDER, command.bizNo());
        if (existing != null) {
            requireSame(existing, hash);
            if (RESERVED.equals(existing.getStatus())) {
                return InventoryOperationView.of(existing);
            }
            throw conflict();
        }
        InventoryOperation operation = newOperation(ORDER, command.bizNo(), null, hash, RESERVED);
        try {
            operationMapper.insert(operation);
        } catch (DuplicateKeyException ex) {
            // 同一订单并发 Reserve：等待首笔事务提交后返回同一预留结果。
            InventoryOperation concurrent = operationMapper.selectByBiz(ORDER, command.bizNo());
            if (concurrent != null && hash.equals(concurrent.getRequestHash())
                    && RESERVED.equals(concurrent.getStatus())) {
                return InventoryOperationView.of(concurrent);
            }
            throw conflict();
        }
        inventoryService.lock(command);
        return InventoryOperationView.of(operationMapper.selectByBiz(ORDER, command.bizNo()));
    }

    @Transactional(rollbackFor = Exception.class)
    public InventoryOperationView confirm(StockCommand command) {
        String hash = orderHash(command);
        InventoryOperation operation = operationMapper.selectForUpdate(ORDER, command.bizNo());
        if (operation == null) {
            if (stockFlowMapper.selectOrderLockFlows(command.bizNo()).isEmpty()) {
                throw conflict();
            }
            operation = newOperation(ORDER, command.bizNo(), null, hash, RESERVED);
            insert(operation);
        }
        requireSame(operation, hash);
        if (CONFIRMED.equals(operation.getStatus())) {
            return InventoryOperationView.of(operation);
        }
        if (!RESERVED.equals(operation.getStatus())) {
            throw conflict();
        }
        inventoryService.deduct(command);
        operationMapper.updateStatus(operation.getId(), CONFIRMED, null);
        return InventoryOperationView.of(operationMapper.selectByBiz(ORDER, command.bizNo()));
    }

    @Transactional(rollbackFor = Exception.class)
    public InventoryOperationView release(StockCommand command) {
        String hash = orderHash(command);
        InventoryOperation operation = operationMapper.selectForUpdate(ORDER, command.bizNo());
        if (operation == null) {
            // TCC 空回滚：Reserve 从未成功，记录 RELEASED 以阻止迟到的 Reserve。
            if (stockFlowMapper.selectOrderLockFlows(command.bizNo()).isEmpty()) {
                operation = newOperation(ORDER, command.bizNo(), null, hash, RELEASED);
                insert(operation);
                return InventoryOperationView.of(operation);
            }
            operation = newOperation(ORDER, command.bizNo(), null, hash, RESERVED);
            insert(operation);
        }
        requireSame(operation, hash);
        if (RELEASED.equals(operation.getStatus())) {
            return InventoryOperationView.of(operation);
        }
        if (!RESERVED.equals(operation.getStatus())) {
            throw conflict();
        }
        inventoryService.release(command);
        operationMapper.updateStatus(operation.getId(), RELEASED, null);
        return InventoryOperationView.of(operationMapper.selectByBiz(ORDER, command.bizNo()));
    }

    @Transactional(rollbackFor = Exception.class)
    public InventoryOperationView restore(StockRestoreCommand command) {
        String hash = restoreHash(command);
        InventoryOperation existing = operationMapper.selectForUpdate(RESTORE, command.bizNo());
        if (existing != null) {
            requireSame(existing, hash);
            if (RESTORED.equals(existing.getStatus())) {
                return InventoryOperationView.of(existing);
            }
            throw conflict();
        }
        InventoryOperation operation = newOperation(
                RESTORE, command.bizNo(), command.refBizNo(), hash, RESTORED);
        insert(operation);
        inventoryService.restore(command);
        return InventoryOperationView.of(operationMapper.selectByBiz(RESTORE, command.bizNo()));
    }

    public InventoryOperationView status(String operationType, String bizNo) {
        InventoryOperation operation = operationMapper.selectByBiz(
                operationType == null ? ORDER : operationType.trim().toUpperCase(),
                bizNo);
        if (operation == null) {
            throw new BusinessException(InventoryErrorCode.STOCK_NOT_FOUND);
        }
        return InventoryOperationView.of(operation);
    }

    @Transactional(rollbackFor = Exception.class)
    public void handleEvent(String eventId,
                            String eventType,
                            String bizNo,
                            String refBizNo,
                            List<StockItem> items) {
        if (operationMapper.inboxExists(eventId) > 0) {
            return;
        }
        operationMapper.insertInbox(eventId, eventType, bizNo);
        switch (eventType) {
            case "INVENTORY_CONFIRM" -> confirm(new StockCommand(bizNo, items));
            case "INVENTORY_RELEASE" -> release(new StockCommand(bizNo, items));
            case "INVENTORY_RESTORE" -> restore(new StockRestoreCommand(bizNo, refBizNo, items));
            default -> throw new BusinessException(InventoryErrorCode.STOCK_COMMAND_INVALID,
                    "未知库存事件类型");
        }
    }

    private void insert(InventoryOperation operation) {
        try {
            operationMapper.insert(operation);
        } catch (DuplicateKeyException ex) {
            throw conflict();
        }
    }

    private void requireSame(InventoryOperation operation, String hash) {
        if (!hash.equals(operation.getRequestHash())) {
            throw new BusinessException(InventoryErrorCode.STOCK_OPERATION_CONFLICT,
                    "相同业务标识携带了不同库存参数");
        }
    }

    private InventoryOperation newOperation(String type,
                                            String bizNo,
                                            String refBizNo,
                                            String hash,
                                            String status) {
        InventoryOperation operation = new InventoryOperation();
        operation.setOperationId(UUID.randomUUID().toString());
        operation.setOperationType(type);
        operation.setBizNo(bizNo);
        operation.setRefBizNo(refBizNo);
        operation.setRequestHash(hash);
        operation.setStatus(status);
        return operation;
    }

    private String orderHash(StockCommand command) {
        if (command == null) {
            throw new BusinessException(InventoryErrorCode.STOCK_COMMAND_INVALID);
        }
        String items = command.items().stream()
                .sorted(Comparator.comparing(StockItem::skuId))
                .map(item -> item.skuId() + ":" + item.quantity())
                .reduce((left, right) -> left + "," + right)
                .orElse("");
        return sha256(command.bizNo() + "|" + items);
    }

    private String restoreHash(StockRestoreCommand command) {
        if (command == null) {
            throw new BusinessException(InventoryErrorCode.STOCK_COMMAND_INVALID);
        }
        String items = command.items().stream()
                .sorted(Comparator.comparing(StockItem::skuId))
                .map(item -> item.skuId() + ":" + item.quantity())
                .reduce((left, right) -> left + "," + right)
                .orElse("");
        return sha256(command.bizNo() + "|" + command.refBizNo() + "|" + items);
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private BusinessException conflict() {
        return new BusinessException(InventoryErrorCode.STOCK_OPERATION_CONFLICT);
    }
}
