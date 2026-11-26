package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("reviews")
public class Review {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    // BUYER_TO_SELLER：买家评价商品和服务
    // SELLER_TO_BUYER：卖家评价买家
    private String direction;

    // 商品评分或买家评分，范围 1～5。
    private Integer rating;

    // 买家评价时必填；卖家评价时必须为 null。
    private Integer serviceRating;

    private String content;

    private LocalDateTime createdAt;
}