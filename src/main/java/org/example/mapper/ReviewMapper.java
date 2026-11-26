package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.dto.ReviewDto;
import org.example.entity.Order;
import org.example.entity.Review;

import java.util.List;

@Mapper
public interface ReviewMapper extends BaseMapper<Review> {

    /*
     * 新增评价时锁住订单。
     * 同一订单的并发评价请求会依次执行，配合唯一索引防重复。
     * 必须在 Service 的事务中调用。
     */
    @Select("""
            SELECT *
            FROM orders
            WHERE id = #{id}
            FOR UPDATE
            """)
    Order lockOrder(@Param("id") Long id);

    @Select("""
            SELECT COUNT(*)
            FROM reviews
            WHERE order_id = #{orderId}
              AND direction = #{direction}
            """)
    long countExisting(
            @Param("orderId") Long orderId,
            @Param("direction") String direction);

    // 是否曾经购买过该商品，用于非公开商品的可见性检查。
    // EXISTS：只要查到满足条件记录，返回true；查不到返回false
    // 用途：判断这个用户有没有买过这个商品，买过才能看未审核商品的评价
    @Select("""
            SELECT EXISTS(
                SELECT 1
                FROM orders
                WHERE buyer_id = #{buyerId}
                  AND product_id = #{productId}
            )
            """)
    boolean hasBought(
            @Param("buyerId") Long buyerId,
            @Param("productId") Long productId);

    // 当前卖家是否与目标买家存在交易订单。
    @Select("""
            SELECT EXISTS(
                SELECT 1
                FROM orders o
                JOIN products p ON p.id = o.product_id
                WHERE o.buyer_id = #{buyerId}
                  AND p.seller_id = #{sellerId}
            )
            """)
    boolean hasTrade(
            @Param("sellerId") Long sellerId,
            @Param("buyerId") Long buyerId);

    /*
     * productScope=true：查商品收到的买家评价。
     * productScope=false：查买家收到的卖家评价。
     *
     * 这里只使用固定 SQL 和 #{参数}，没有拼接前端输入。
     */
    String SCOPE = """
            FROM reviews r
            JOIN orders o ON o.id = r.order_id
            JOIN products p ON p.id = o.product_id
            WHERE
            <choose>
                <when test="productScope">
                    o.product_id = #{targetId}
                    AND r.direction = 'BUYER_TO_SELLER'
                </when>
                <otherwise>
                    o.buyer_id = #{targetId}
                    AND r.direction = 'SELLER_TO_BUYER'
                </otherwise>
            </choose>
            """;

    @Select("<script>SELECT COUNT(*) " + SCOPE + "</script>")
    long countReviews(
            @Param("productScope") boolean productScope,
            @Param("targetId") Long targetId);

    // 好评定义：rating >= 4。注意不是按 service_rating 计算。
    @Select("<script>SELECT COUNT(*) " + SCOPE
            + " AND r.rating >= 4 </script>")
    long countPositive(
            @Param("productScope") boolean productScope,
            @Param("targetId") Long targetId);

    @Select("""
            <script>
            SELECT r.*,
                   u.name AS reviewerName,
                   u.role AS reviewerRole,
                   u.shop_name AS reviewerShopName
            FROM reviews r
            JOIN orders o ON o.id = r.order_id
            JOIN products p ON p.id = o.product_id
            JOIN users u ON u.id =
                CASE
                    WHEN r.direction = 'BUYER_TO_SELLER'
                    THEN o.buyer_id
                    ELSE p.seller_id
                END
            WHERE
            <choose>
                <when test="productScope">
                    o.product_id = #{targetId}
                    AND r.direction = 'BUYER_TO_SELLER'
                </when>
                <otherwise>
                    o.buyer_id = #{targetId}
                    AND r.direction = 'SELLER_TO_BUYER'
                </otherwise>
            </choose>
            ORDER BY r.created_at DESC, r.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ReviewDto.Row> findPage(
            @Param("productScope") boolean productScope,
            @Param("targetId") Long targetId,
            @Param("offset") long offset,
            @Param("limit") int limit);
}