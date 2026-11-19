package com.mallagent.inventory.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("inventory_operation")
public class InventoryOperation {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String operationId;
    private String operationType;
    private String bizNo;
    private String refBizNo;
    private String requestHash;
    private String status;
    private String lastError;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
