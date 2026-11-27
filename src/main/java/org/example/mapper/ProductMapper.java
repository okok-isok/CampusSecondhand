package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.example.entity.Product;

public interface ProductMapper extends BaseMapper<Product> {
    // 累加购买件数而非订单条数；只统计已收货且未完成退款的交易。
    @org.apache.ibatis.annotations.Select("SELECT COALESCE(SUM(quantity),0) FROM orders WHERE product_id=#{id} AND received_at IS NOT NULL AND status <> 'REFUNDED'")
    long soldQuantity(@org.apache.ibatis.annotations.Param("id") Long id);
}
