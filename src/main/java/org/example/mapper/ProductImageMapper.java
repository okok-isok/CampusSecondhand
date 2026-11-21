package org.example.mapper;

import org.apache.ibatis.annotations.*;

import org.example.entity.ProductImage;

import java.util.List;

@Mapper
public interface ProductImageMapper {

    /**
     * 查询商品图片，按显示顺序排序。
     */
    @Select("""
        SELECT product_id, file_id, sort_order
        FROM product_images
        WHERE product_id = #{productId}
        ORDER BY sort_order ASC
        """)
    List<ProductImage> findByProductId(
            @Param("productId") Long productId
    );

    /**
     * 批量插入商品图片。
     */
    @Insert("""
        INSERT INTO product_images(product_id, file_id, sort_order)
        VALUES(#{productId}, #{fileId}, #{sortOrder})
        """)
    int insertOne(ProductImage image);

    /**
     * 删除商品的全部图片。
     */
    @Delete("""
        DELETE FROM product_images
        WHERE product_id = #{productId}
        """)
    int deleteByProductId(Long productId);

    /**
     * 判断某个图片是否属于商品。
     */
    @Select("""
        SELECT COUNT(*)
        FROM product_images
        WHERE product_id = #{productId}
          AND file_id = #{fileId}
        """)
    long countImage(
            @Param("productId") Long productId,
            @Param("fileId") String fileId
    );

    /**
     * 检查上传文件是否存在，并且确实是商品图片。
     * 商品表的外键只检查文件存在，purpose 检查用于避免把身份证等文件绑定到商品。
     */
    @Select("""
        SELECT COUNT(*)
        FROM uploaded_files
        WHERE id = #{fileId}
          AND purpose = 'PRODUCT'
        """)
    long countProductFile(@Param("fileId") String fileId);
}
