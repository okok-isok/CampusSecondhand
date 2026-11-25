package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("checkout_batches")
public class CheckoutBatch {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long buyerId;
    private String idempotencyKey;
    private String requestHash;
    private LocalDateTime createdAt;
}
