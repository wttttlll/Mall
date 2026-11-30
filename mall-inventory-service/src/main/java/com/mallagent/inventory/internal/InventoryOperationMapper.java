package com.mallagent.inventory.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface InventoryOperationMapper extends BaseMapper<InventoryOperation> {

    @Select("""
            SELECT id, operation_id, operation_type, biz_no, ref_biz_no, request_hash,
                   status, last_error, created_at, updated_at
            FROM inventory_operation
            WHERE operation_type = #{type} AND biz_no = #{bizNo}
            FOR UPDATE
            """)
    InventoryOperation selectForUpdate(@Param("type") String type, @Param("bizNo") String bizNo);

    @Select("""
            SELECT id, operation_id, operation_type, biz_no, ref_biz_no, request_hash,
                   status, last_error, created_at, updated_at
            FROM inventory_operation
            WHERE operation_type = #{type} AND biz_no = #{bizNo}
            """)
    InventoryOperation selectByBiz(@Param("type") String type, @Param("bizNo") String bizNo);

    @Update("""
            UPDATE inventory_operation
            SET status = #{status}, last_error = #{lastError}, updated_at = CURRENT_TIMESTAMP(3)
            WHERE id = #{id}
            """)
    int updateStatus(@Param("id") Long id,
                     @Param("status") String status,
                     @Param("lastError") String lastError);

    @Insert("""
            INSERT INTO inventory_inbox (event_id, event_type, biz_no)
            VALUES (#{eventId}, #{eventType}, #{bizNo})
            """)
    int insertInbox(@Param("eventId") String eventId,
                    @Param("eventType") String eventType,
                    @Param("bizNo") String bizNo);

    @Select("SELECT COUNT(*) FROM inventory_inbox WHERE event_id = #{eventId}")
    int inboxExists(@Param("eventId") String eventId);
}
