package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.entity.ReturnRequest;

import java.util.List;

public interface ReturnRequestMapper
        extends BaseMapper<ReturnRequest> {

    @Select("""
        SELECT *
        FROM return_requests
        WHERE order_id = #{orderId}
        FOR UPDATE
        """)
    ReturnRequest lockByOrderId(@Param("orderId") Long orderId);

    @Select("""
        SELECT *
        FROM return_requests
        WHERE id = #{id}
        FOR UPDATE
        """)
    ReturnRequest lockById(@Param("id") Long id);

    /**
     * BUYER 按订单买家筛选，SELLER 按商品卖家筛选。
     * 所有参数均通过绑定传入，不直接拼接用户输入。
     */
    String FILTER = """
        FROM return_requests r
        JOIN orders o ON o.id = r.order_id
        JOIN products p ON p.id = o.product_id
        WHERE
            (
                (#{side} = 'BUYER' AND o.buyer_id = #{userId})
                OR
                (#{side} = 'SELLER' AND p.seller_id = #{userId})
            )
        <if test="status != null">
            AND r.status = #{status}
        </if>
        """;

    //`<script>`、`<if test="">`：MyBatis 动态 SQL，
    // status 不为 null 的时候，才拼接 AND 条件

    //统计符合条件的退货总数（分页用，算 total）
    @Select("<script> SELECT COUNT(*) " + FILTER + "</script>")
    long countVisible(
            @Param("userId") Long userId,
            @Param("side") String side,
            @Param("status") String status
    );

    //查询当前页的退货记录
    @Select("<script> SELECT r.* " + FILTER + """
        ORDER BY r.requested_at DESC, r.id DESC
        LIMIT #{limit} OFFSET #{offset}
        </script>
        """)
    List<ReturnRequest> findVisible(
            @Param("userId") Long userId,
            @Param("side") String side,
            @Param("status") String status,
            @Param("limit") int limit,
            @Param("offset") long offset
    );
}