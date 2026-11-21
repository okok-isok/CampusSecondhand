package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("products")
public class Product {

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 商品卖家，对应 users.id
     */
    private Long sellerId;

    private String name;

    private String category;

    /**
     * 数据库 DECIMAL(12,2)
     */
    private BigDecimal originalPrice;

    private BigDecimal salePrice;

    private String sizeDescription;

    private String usageInstructions;

    private Boolean negotiable;

    /**
     * 1 到 10，10 表示全新
     */
    private Integer conditionLevel;

    private Integer stock;

    /**
     * PENDING / APPROVED / REJECTED / OFF_SHELF
     */
    private String status;

    private String auditReason;

    private Long auditedBy;

    private LocalDateTime auditedAt;

    private LocalDateTime createdAt;
}