package org.example.service;

import org.example.dto.ReturnDto;

public interface ReturnService {

    //买家发起退货申请
    ReturnDto.Item requestReturn(
            Long userId,
            Long orderId,
            String reason
    );

    //分页查询退货（买家查自己的，卖家查卖出的）
    ReturnDto.Page listReturns(
            Long userId,
            String side,
            String status,
            int page,
            int pageSize
    );

    //卖家审核退货（同意 / 拒绝）
    ReturnDto.Item decideReturn(
            Long userId,
            Long returnId,
            boolean approved,
            String reason
    );

    //卖家确认收到退货，执行退款、退积分、恢复库存
    ReturnDto.Item receiveReturn(
            Long userId,
            Long returnId
    );
}