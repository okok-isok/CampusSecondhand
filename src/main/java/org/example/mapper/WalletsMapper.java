package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.entity.Wallets;

public interface WalletsMapper extends BaseMapper<Wallets> {

    @Select("""
        SELECT user_id, balance, frozen_amount, points
        FROM wallets
        WHERE user_id = #{userId}
        FOR UPDATE
        """)
    Wallets lockByUserId(@Param("userId") long userId);
}