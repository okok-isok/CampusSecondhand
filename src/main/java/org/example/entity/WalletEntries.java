package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("wallet_entries")
public class WalletEntries {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private Long orderId;
    private Long operatorId;

    private String eventKey;
    private String requestHash;
    private String type;

    private BigDecimal balanceDelta;
    private BigDecimal frozenDelta;
    private Long pointsDelta;

    private BigDecimal balanceAfter;
    private BigDecimal frozenAfter;
    private Long pointsAfter;

    private LocalDateTime createdAt;
}