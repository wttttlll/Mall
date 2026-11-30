package com.mallagent.trade.outbox;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OutboxEventMapper extends BaseMapper<OutboxEvent> {

    @Select("""
            SELECT id, event_id, event_type, business_type, biz_no, ref_biz_no, payload,
                   status, retry_count, next_retry_at, lease_until, lease_token, last_error,
                   created_at, published_at
            FROM outbox_event
            WHERE status = 'PENDING' AND next_retry_at <= CURRENT_TIMESTAMP(3)
            ORDER BY id
            LIMIT #{limit}
            """)
    List<OutboxEvent> selectDue(@Param("limit") int limit);

    @Update("""
            UPDATE outbox_event
            SET status = 'PUBLISHING',
                lease_until = DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL 30 SECOND),
                lease_token = #{token}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int claim(@Param("id") Long id, @Param("token") String token);

    @Update("""
            UPDATE outbox_event
            SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP(3), last_error = NULL
            WHERE id = #{id} AND status = 'PUBLISHING' AND lease_token = #{token}
            """)
    int markPublished(@Param("id") Long id, @Param("token") String token);

    @Update("""
            UPDATE outbox_event
            SET status = 'PENDING',
                retry_count = retry_count + 1,
                next_retry_at = DATE_ADD(CURRENT_TIMESTAMP(3),
                    INTERVAL LEAST(300, POW(2, LEAST(retry_count + 1, 8))) SECOND),
                last_error = #{error},
                lease_until = NULL
            WHERE id = #{id} AND status = 'PUBLISHING' AND lease_token = #{token}
            """)
    int markFailed(@Param("id") Long id, @Param("token") String token, @Param("error") String error);

    @Update("""
            UPDATE outbox_event
            SET status = 'PENDING', lease_until = NULL, lease_token = NULL
            WHERE status = 'PUBLISHING' AND lease_until < CURRENT_TIMESTAMP(3)
            """)
    int recoverExpiredLeases();

    @Update("""
            UPDATE outbox_event
            SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP(3), last_error = NULL
            WHERE event_id = #{eventId} AND status IN ('PENDING', 'PUBLISHING')
            """)
    int markPublishedByEventId(@Param("eventId") String eventId);
}
