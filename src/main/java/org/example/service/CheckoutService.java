package org.example.service;

import org.example.dto.CheckoutDto;

public interface CheckoutService {

    CheckoutDto.Outcome checkout(
            Long buyerId,
            String idempotencyKey,//幂等键
            CheckoutDto.Input input//解析校验好的前端数据
    );
}