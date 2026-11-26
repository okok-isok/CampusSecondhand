package org.example.service;

import org.example.dto.ReviewDto;

public interface ReviewService {

    ReviewDto.Item create(//新增评价
            Long userId,
            Long orderId,
            ReviewDto.Input input);

    ReviewDto.Page listProductReviews(//查询商品评价
            Long viewerId,
            Long productId,
            int page,
            int pageSize);

    ReviewDto.BuyerPage listBuyerReviews(//查询买家收到的评价
            Long viewerId,
            Long buyerId,
            int page,
            int pageSize);
}