package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.dto.CartDto;
import org.example.entity.CartItem;
import org.example.entity.Product;

import java.util.List;

public interface CartItemMapper extends BaseMapper<CartItem> {

    /**
     * 使用当前商品和卖家资料组成购物车响应。
     *
     * product_images 的 sort_order=0 是封面。
     * 该表的联合主键保证一个商品最多只有一张 sort_order=0 的图片。
     *
     * 不按商品审核状态过滤：
     * 已下架商品仍应留在购物车，前端才能显示不可购买原因并允许删除。
     */
    String SELECT_VIEW = """
        SELECT
            c.id,
            c.product_id,
            p.seller_id,
            CASE
                WHEN u.role = 'MERCHANT' THEN u.shop_name
                ELSE CONCAT(u.name, '的二手商品')
            END AS seller_display_name,
            p.name AS product_name,
            pi.file_id AS cover_image_id,
            p.sale_price AS unit_price,
            c.quantity,
            p.stock,
            p.status AS product_status,
            u.audit_status AS seller_audit_status,
            (u.deleted_at IS NOT NULL) AS seller_deleted
        FROM cart_items c
        JOIN products p ON p.id = c.product_id
        JOIN users u ON u.id = p.seller_id
        LEFT JOIN product_images pi
            ON pi.product_id = p.id AND pi.sort_order = 0
        """;

    @Select(SELECT_VIEW + """
        WHERE c.user_id = #{userId}
        ORDER BY c.id DESC
        """)
    List<CartDto.Row> findViews(@Param("userId") Long userId);

    /**
     * 同时按购物车项 ID 和用户 ID 查询，防止查询别人的购物车项。
     */
    @Select(SELECT_VIEW + """
        WHERE c.id = #{id} AND c.user_id = #{userId}
        """)
    CartDto.Row findView(
            @Param("id") Long id,
            @Param("userId") Long userId
    );

    @Select("""
        SELECT id, user_id, product_id, quantity
        FROM cart_items
        WHERE user_id = #{userId} AND product_id = #{productId}
        """)
    CartItem findByUserAndProduct(
            @Param("userId") Long userId,
            @Param("productId") Long productId
    );

    @Select("""
        SELECT id, user_id, product_id, quantity
        FROM cart_items
        WHERE id = #{id} AND user_id = #{userId}
        """)
    CartItem findOwned(
            @Param("id") Long id,
            @Param("userId") Long userId
    );

    /**
     * 加购和修改数量时读取并锁定商品。
     * 必须在事务里调用，事务结束后锁自动释放。
     *
     * 锁定只让当前校验与保存按顺序完成，不代表预留库存。
     */
    @Select("""
        SELECT *
        FROM products
        WHERE id = #{productId}
        FOR UPDATE
        """)
    Product lockProduct(@Param("productId") Long productId);
}