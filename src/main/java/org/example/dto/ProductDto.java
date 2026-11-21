package org.example.dto;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.List;

public final class ProductDto {

    private ProductDto() {
    }

    /**
     * 创建或修改商品时使用。
     *
     * 金额使用 String，是因为接口文档规定金额以字符串传输。
     */
    public record ProductInput(

            @NotBlank
            @Size(max = 100)
            String name,

            @NotBlank
            @Size(max = 50)
            String category,

            /**
             * 例如：60.00
             */
            @NotBlank
            String originalPrice,

            /**
             * 例如：30.00
             */
            @NotBlank
            String salePrice,

            @NotBlank
            @Size(max = 100)
            String sizeDescription,

            @NotBlank
            @Size(max = 5000)
            String usageInstructions,

            @NotNull
            Boolean negotiable,

            @NotNull
            @Min(1)
            @Max(10)
            Integer conditionLevel,

            @NotNull
            @Min(0)
            Integer stock,

            /**
             * 至少一张图片。
             * 第一个 fileId 是封面。
             */
            @NotEmpty
            List<String> imageIds
    ) {
    }

    /**
     * 对外返回的商品对象。
     */
    public record ProductResponse(
            String id,
            String sellerId,
            String sellerDisplayName,
            String name,
            String category,
            String originalPrice,
            String salePrice,
            String sizeDescription,
            String usageInstructions,
            Boolean negotiable,
            Integer conditionLevel,
            Integer stock,
            String status,
            String auditReason,
            List<String> imageIds,
            long sales,
            Double positiveRate,
            OffsetDateTime createdAt
    ) {
    }

    /**
     * 商品分页响应。
     */
    public record ProductPage(
            int page,
            int pageSize,
            long total,
            List<ProductResponse> items
    ) {
    }
}