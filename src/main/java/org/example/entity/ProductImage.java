package org.example.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("product_images")
public class ProductImage {

    /**
     * 商品 ID
     */
    private Long productId;

    /**
     * uploaded_files.id
     */
    private String fileId;

    /**
     * 从 0 开始，0 为封面
     */
    private Integer sortOrder;
}