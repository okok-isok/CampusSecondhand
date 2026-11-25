package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.example.entity.CheckoutBatch;

//负责批次
//- CheckoutBatchMapper：操作 `checkout_batches` 结算批次表（一次结算一条批次记录，幂等键存在这里）
//- OrderMapper：操作 `orders` 订单表（一次结算可能生成多条订单，一个商品一条 order）
public interface CheckoutBatchMapper
        extends BaseMapper<CheckoutBatch> {
}