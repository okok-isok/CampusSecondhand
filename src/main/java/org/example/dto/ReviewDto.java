package org.example.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;
import org.example.entity.Review;

import java.time.OffsetDateTime;
import java.util.List;

public class ReviewDto {

    // Controller 校验 JSON 类型后，构造这个输入对象。
    // **入参 DTO** → 前端传给后端
    public record Input(
            Integer rating,
            Integer serviceRating,
            String content
    ) {
    }

    /*
     * 接口公开返回的评价对象。
     *
     * ALWAYS 确保 serviceRating=null 时仍然返回这个字段，
     * 因为接口文档规定 serviceRating 是必需的响应字段。
     */
    //`Item / Page / BuyerPage`：**出参 DTO** → 后端加工后传给前端
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(
            String id,
            String direction,
            String reviewerDisplayName,
            Integer rating,
            Integer serviceRating,
            String content,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            OffsetDateTime createdAt
    ) {
    }

    // 商品评价列表。
    public record Page(
            int page,
            int pageSize,
            long total,
            List<Item> items
    ) {
    }

    // 买家收到的评价列表，比普通分页多一个好评率。
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record BuyerPage(
            int page,
            int pageSize,
            long total,
            List<Item> items,
            Double positiveRate
    ) {
    }

    /*
     * Mapper 联表查询的内部结果。
     * 不直接返回给前端，避免泄露真实姓名等内部字段。
     */
    @Getter
    @Setter
    public static class Row extends Review {
        private String reviewerName;
        private String reviewerRole;
        private String reviewerShopName;
    }
}