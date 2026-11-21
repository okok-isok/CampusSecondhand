package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.example.entity.Users;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UsersMapper extends BaseMapper<Users> {

    @org.apache.ibatis.annotations.Select("""
    SELECT * FROM users WHERE id = #{id} FOR UPDATE
    """)
    Users lockById(@org.apache.ibatis.annotations.Param("id") long id);
}


