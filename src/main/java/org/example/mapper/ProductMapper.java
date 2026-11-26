package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.example.entity.Product;

public interface ProductMapper extends BaseMapper<Product> {
    @org.apache.ibatis.annotations.Select("SELECT COALESCE(SUM(quantity),0) FROM orders WHERE product_id=#{id} AND received_at IS NOT NULL AND status <> 'REFUNDED'")
    long soldQuantity(@org.apache.ibatis.annotations.Param("id") Long id);
}
