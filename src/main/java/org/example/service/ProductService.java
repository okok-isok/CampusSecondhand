package org.example.service;

import org.example.dto.ProductDto;
import org.example.entity.Users;

public interface ProductService {
    ProductDto.ProductPage adminList(Users admin, String status, int page, int pageSize);

    ProductDto.ProductResponse audit(Users admin, Long id, com.fasterxml.jackson.databind.JsonNode input);

    /**
     * 创建商品。
     */
    ProductDto.ProductResponse create(
            Users loginUser,
            ProductDto.ProductInput input
    );

    /**
     * 浏览已经审核通过的商品。
     */
    ProductDto.ProductPage search(
            String keyword,
            String category,
            Long sellerId,
            String sortBy,
            String sortOrder,
            int page,
            int pageSize
    );

    /**
     * 查询商品详情。
     */
    ProductDto.ProductResponse getDetail(
            Long productId,
            Users loginUser
    );

    /**
     * 修改 REJECTED 或 OFF_SHELF 商品。
     */
    ProductDto.ProductResponse replace(
            Long productId,
            Users loginUser,
            ProductDto.ProductInput input
    );

    /**
     * 下架商品。
     */
    void unlist(
            Long productId,
            Users loginUser
    );

    /**
     * 查看当前卖家的商品。
     */
    ProductDto.ProductPage listMine(
            Users loginUser,
            String view,
            int page,
            int pageSize
    );
}
