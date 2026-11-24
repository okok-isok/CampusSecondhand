package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("cart_items")
public class CartItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    // 当前登录用户的 ID，不能由客户端指定。
    private Long userId;

    private Long productId;

    // 必须大于 0。
    private Integer quantity;
}