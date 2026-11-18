package com.mallagent.module.user.service;

import com.mallagent.framework.security.TokenVersionService;
import com.mallagent.module.user.entity.AuthVersionSync;
import com.mallagent.module.user.entity.SysUser;
import com.mallagent.module.user.mapper.AuthVersionSyncMapper;
import com.mallagent.module.user.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 权限版本变更与 Redis 同步。
 *
 * <p>数据库是权威来源；提交前删除 Redis 版本 Key，确保旧缓存不会覆盖新版本。
 * 提交后写新版本，失败记录 auth_version_sync 并定时补偿；Gateway 在 Key 缺失时
 * 回源用户服务权威版本。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthVersionService {

    private final SysUserMapper userMapper;
    private final TokenVersionService tokenVersionService;
    private final AuthVersionSyncMapper syncMapper;

    /**
     * 在业务事务内递增用户版本；必须在调用方事务中执行。
     */
    public void bumpUsers(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        List<Long> ids = userIds.stream().distinct().toList();
        ids.forEach(tokenVersionService::invalidateBeforeCommit);
        userMapper.incrementTokenVersion(ids);
        List<SysUser> users = userMapper.selectBatchIds(ids);
        Map<Long, Integer> versions = users.stream()
                .collect(Collectors.toMap(SysUser::getId,
                        user -> user.getTokenVersion() == null ? 0 : user.getTokenVersion(),
                        (left, right) -> left));
        afterCommit(() -> versions.forEach(this::syncOrRecord));
    }

    @Scheduled(fixedDelay = 30000, initialDelay = 30000)
    public void retryPending() {
        List<AuthVersionSync> due = syncMapper.selectDue();
        for (AuthVersionSync item : due) {
            try {
                tokenVersionService.cacheStrict(item.getUserId(), item.getTargetVersion());
                syncMapper.deleteByUserId(item.getUserId());
            } catch (Exception ex) {
                log.warn("权限版本 Redis 补偿失败 userId={} version={}",
                        item.getUserId(), item.getTargetVersion(), ex);
                syncMapper.markFailed(item.getUserId(), ex.getMessage());
            }
        }
    }

    private void syncOrRecord(Long userId, Integer version) {
        if (version == null) {
            return;
        }
        try {
            tokenVersionService.cacheStrict(userId, version);
            syncMapper.deleteByUserId(userId);
        } catch (Exception ex) {
            log.warn("权限版本 Redis 同步失败，记录补偿 userId={} version={}", userId, version, ex);
            syncMapper.upsert(userId, version, ex.getMessage());
        }
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
