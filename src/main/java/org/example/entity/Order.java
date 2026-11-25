package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("orders")
public class Order {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long checkoutId;
    private Long buyerId;
    private Long productId;

    // 名称和单价必须保存下单时的快照。
    // 后续商品改名或改价，不应影响历史订单。
    private String productName;
    private BigDecimal unitPrice;

    private Integer quantity;
    private Long pointsUsed;
    private BigDecimal cashAmount;

    // 保存下单时费率，后续商家升级不影响该订单。
    private BigDecimal feeRate;
    private BigDecimal feeAmount;

    private String status;

    private LocalDateTime meetingAt;
    private String meetingPlace;
    private LocalDateTime meetingConfirmedAt;
    private LocalDateTime receivedAt;
    private LocalDateTime rewardsGrantedAt;
    private LocalDateTime createdAt;
}