package com.mallagent.module.user.service;

import com.mallagent.framework.security.TokenVersionService;
import com.mallagent.module.user.entity.AuthVersionSync;
import com.mallagent.module.user.entity.SysUser;
import com.mallagent.module.user.mapper.AuthVersionSyncMapper;
import com.mallagent.module.user.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthVersionServiceTest {

    private final SysUserMapper userMapper = mock(SysUserMapper.class);
    private final TokenVersionService tokenVersionService = mock(TokenVersionService.class);
    private final AuthVersionSyncMapper syncMapper = mock(AuthVersionSyncMapper.class);
    private final AuthVersionService service =
            new AuthVersionService(userMapper, tokenVersionService, syncMapper);

    @Test
    void preCommitRedisFailureAbortsBeforeDatabaseIncrement() {
        doThrow(new IllegalStateException("redis down"))
                .when(tokenVersionService).invalidateBeforeCommit(1L);

        assertThatThrownBy(() -> service.bumpUsers(List.of(1L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("redis down");
        verify(userMapper, never()).incrementTokenVersion(anyCollection());
    }

    @Test
    void postCommitRedisFailureIsRecordedForRetry() {
        SysUser user = new SysUser();
        user.setId(1L);
        user.setTokenVersion(2);
        when(userMapper.selectBatchIds(List.of(1L))).thenReturn(List.of(user));
        doThrow(new IllegalStateException("redis down"))
                .when(tokenVersionService).cacheStrict(1L, 2);

        service.bumpUsers(List.of(1L));

        verify(tokenVersionService).invalidateBeforeCommit(1L);
        verify(userMapper).incrementTokenVersion(List.of(1L));
        verify(syncMapper).upsert(1L, 2, "redis down");
    }

    @Test
    void successfulPostCommitSyncClearsPendingRecord() {
        SysUser user = new SysUser();
        user.setId(1L);
        user.setTokenVersion(2);
        when(userMapper.selectBatchIds(List.of(1L))).thenReturn(List.of(user));

        service.bumpUsers(List.of(1L));

        verify(tokenVersionService).cacheStrict(1L, 2);
        verify(syncMapper).deleteByUserId(1L);
        verify(syncMapper, never()).upsert(any(), anyInt(), any());
    }

    @Test
    void retryPendingDeletesSuccessAndMarksFailed() {
        AuthVersionSync success = sync(1L, 2);
        AuthVersionSync failure = sync(2L, 5);
        when(syncMapper.selectDue()).thenReturn(List.of(success, failure));
        doThrow(new IllegalStateException("still down"))
                .when(tokenVersionService).cacheStrict(2L, 5);

        service.retryPending();

        verify(syncMapper).deleteByUserId(1L);
        verify(syncMapper).markFailed(2L, "still down");
    }

    private AuthVersionSync sync(Long userId, int version) {
        AuthVersionSync sync = new AuthVersionSync();
        sync.setUserId(userId);
        sync.setTargetVersion(version);
        return sync;
    }
}
