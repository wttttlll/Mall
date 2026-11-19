package com.mallagent.module.order.intent;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("order_creation_intent")
public class OrderCreationIntent {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private Long userId;
    private String idempotencyKey;
    private String status;
    private String payload;
    private String lastError;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
