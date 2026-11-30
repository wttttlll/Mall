package com.mallagent.module.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mallagent.module.user.entity.AuthVersionSync;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface AuthVersionSyncMapper extends BaseMapper<AuthVersionSync> {

    @Insert("""
            INSERT INTO auth_version_sync
                (user_id, target_version, status, retry_count, next_retry_at, last_error, created_at, updated_at)
            VALUES
                (#{userId}, #{targetVersion}, 'PENDING', 0, CURRENT_TIMESTAMP(3), #{lastError},
                 CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3))
            ON DUPLICATE KEY UPDATE
                target_version = VALUES(target_version),
                status = 'PENDING',
                retry_count = 0,
                next_retry_at = CURRENT_TIMESTAMP(3),
                last_error = VALUES(last_error),
                updated_at = CURRENT_TIMESTAMP(3)
            """)
    int upsert(@Param("userId") Long userId,
               @Param("targetVersion") int targetVersion,
               @Param("lastError") String lastError);

    @Select("""
            SELECT user_id, target_version, status, retry_count, next_retry_at, last_error,
                   created_at, updated_at
            FROM auth_version_sync
            WHERE status = 'PENDING'
              AND next_retry_at <= CURRENT_TIMESTAMP(3)
            ORDER BY user_id
            LIMIT 100
            """)
    List<AuthVersionSync> selectDue();

    @Delete("DELETE FROM auth_version_sync WHERE user_id = #{userId}")
    int deleteByUserId(@Param("userId") Long userId);

    @Update("""
            UPDATE auth_version_sync
            SET retry_count = retry_count + 1,
                next_retry_at = DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL 30 SECOND),
                last_error = #{lastError},
                updated_at = CURRENT_TIMESTAMP(3)
            WHERE user_id = #{userId}
            """)
    int markFailed(@Param("userId") Long userId, @Param("lastError") String lastError);
}
