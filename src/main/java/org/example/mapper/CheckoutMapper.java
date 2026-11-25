package org.example.mapper;

import org.apache.ibatis.annotations.*;
import org.example.entity.CartItem;

public interface CheckoutMapper {

    /**
     * 锁定当前用户选中的购物车项。
     * 同时按 user_id 查询，防止结算别人的购物车。
     */
    @Select("""
        SELECT id, user_id, product_id, quantity
        FROM cart_items
        WHERE id = #{id} AND user_id = #{userId}
        FOR UPDATE
        """)
    CartItem lockCart(
            @Param("id") Long id,
            @Param("userId") Long userId
    );

    /**
     * 即使上层已经锁定商品，也保留 SQL 条件。
     * 更新行数为 0 表示商品状态或库存不满足要求。
     */
    @Update("""
        UPDATE products
        SET stock = stock - #{quantity}
        WHERE id = #{productId}
          AND status = 'APPROVED'
          AND stock >= #{quantity}
        """)
    int deductStock(
            @Param("productId") Long productId,
            @Param("quantity") int quantity
    );

    @Delete("""
        DELETE FROM cart_items
        WHERE id = #{id} AND user_id = #{userId}
        """)
    int deleteCart(
            @Param("id") Long id,
            @Param("userId") Long userId
    );
}