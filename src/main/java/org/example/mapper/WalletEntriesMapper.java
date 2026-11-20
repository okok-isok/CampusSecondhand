package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.entity.WalletEntries;

import java.util.List;

public interface WalletEntriesMapper extends BaseMapper<WalletEntries> {

    @Select("""
        SELECT *
        FROM wallet_entries
        WHERE user_id = #{userId}
        ORDER BY created_at DESC, id DESC
        LIMIT #{limit} OFFSET #{offset}
        """)
    List<WalletEntries> findPage(
            @Param("userId") long userId,
            @Param("limit") int limit,
            @Param("offset") long offset
    );
}