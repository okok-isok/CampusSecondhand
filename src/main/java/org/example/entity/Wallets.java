package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("wallets")
public class Wallets {

    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;

    private BigDecimal balance;
    private BigDecimal frozenAmount;
    private Long points;
}