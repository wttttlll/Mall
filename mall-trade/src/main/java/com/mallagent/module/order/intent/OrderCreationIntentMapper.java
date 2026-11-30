package com.mallagent.module.order.intent;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface OrderCreationIntentMapper extends BaseMapper<OrderCreationIntent> {

    @Select("""
            SELECT id, order_no, user_id, idempotency_key, status, payload, last_error, created_at, updated_at
            FROM order_creation_intent
            WHERE status = 'RESERVING' AND created_at < DATE_SUB(CURRENT_TIMESTAMP(3), INTERVAL #{seconds} SECOND)
            ORDER BY id LIMIT 100
            """)
    List<OrderCreationIntent> selectStaleReserving(@Param("seconds") int seconds);

    @Update("""
            UPDATE order_creation_intent
            SET status = #{status}, last_error = #{lastError}, updated_at = CURRENT_TIMESTAMP(3)
            WHERE order_no = #{orderNo}
            """)
    int updateStatus(@Param("orderNo") String orderNo,
                     @Param("status") String status,
                     @Param("lastError") String lastError);
}
