package org.example.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

public final class CartDto {

    private CartDto() {
    }

    /**
     * Mapper 联表查询的内部结果。
     * 包含商品、卖家状态，供服务层判断能否购买。
     */
    @Data
    public static class Row {
        private Long id;
        private Long productId;
        private Long sellerId;
        private String sellerDisplayName;
        private String productName;
        private String coverImageId;
        private BigDecimal unitPrice;
        private Integer quantity;
        private Integer stock;

        // 以下字段只用于服务端判断，不直接返回给客户端。
        private String productStatus;
        private String sellerAuditStatus;
        private Boolean sellerDeleted;
    }

    /**
     * 对应 openapi.yaml 中的 CartItem。
     */
    public record Item(
            String id,
            String productId,
            String sellerId,
            String sellerDisplayName,
            String productName,
            String coverImageId,
            String unitPrice,
            int quantity,
            int stock,
            boolean purchasable,//purchasable：布尔值，true = 可以买；false = 不能买
            String unavailableReason//不能买的原因
    ) {
    }

    /**
     * GET /cart/items 的顶层结构只有 items。
     * 不使用 Result 包装，也不添加分页字段。
     */
    public record CartResponse(List<Item> items) {
    }

    /**
     * created=true：新增一行，控制器返回 201。
     * created=false：更新已有数量，控制器返回 200。
     */
    public record AddOutcome(boolean created, Item item) {
    }
}