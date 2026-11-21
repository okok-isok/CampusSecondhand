package org.example.service;

import org.example.dto.WalletResponse;

public interface RechargeService {

    public record Outcome(
            boolean created,
            WalletResponse.Entry entry
    ) {}

    Outcome recharge(
            Long adminId,
            Long targetUserId,
            String idempotencyKey,
            String amount
    );
}