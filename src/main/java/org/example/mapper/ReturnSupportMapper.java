package org.example.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.example.entity.Order;
import org.example.entity.Product;

public interface ReturnSupportMapper {

    @Select("""
        SELECT *
        FROM orders
        WHERE id = #{id}
        FOR UPDATE
        """)
    Order lockOrder(@Param("id") Long id);

    @Select("""
        SELECT *
        FROM products
        WHERE id = #{id}
        FOR UPDATE
        """)
    Product lockProduct(@Param("id") Long id);

    /**
     * 只恢复库存，不改变商品状态。
     * 例如 OFF_SHELF 商品退货后仍保持 OFF_SHELF。
     */
    @Update("""
        UPDATE products
        SET stock = stock + #{quantity}
        WHERE id = #{id}
          AND stock <= 2147483647 - #{quantity}
        """)
    int restoreStock(
            @Param("id") Long id,
            @Param("quantity") int quantity
    );
}