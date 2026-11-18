package com.mallagent.module.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 权限版本 Redis 同步失败记录。
 */
@Data
@TableName("auth_version_sync")
public class AuthVersionSync {

    @TableId(type = IdType.INPUT)
    private Long userId;

    private Integer targetVersion;

    private String status;

    private Integer retryCount;

    private LocalDateTime nextRetryAt;

    private String lastError;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
