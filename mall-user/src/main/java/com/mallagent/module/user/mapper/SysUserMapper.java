package com.mallagent.module.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mallagent.module.user.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;

@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    @Update("""
            <script>
            UPDATE sys_user
            SET token_version = token_version + 1,
                updated_at = CURRENT_TIMESTAMP(3)
            WHERE id IN
            <foreach collection="userIds" item="userId" open="(" separator="," close=")">
                #{userId}
            </foreach>
            </script>
            """)
    int incrementTokenVersion(@Param("userIds") Collection<Long> userIds);
}
