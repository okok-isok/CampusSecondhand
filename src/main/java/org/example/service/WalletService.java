package org.example.service;

import org.example.dto.WalletResponse;

public interface WalletService {

    /**
     * 获取当前用户钱包
     */
    WalletResponse.Summary getWallet(Long userId);

    /**
     * 获取当前用户钱包流水
     */
    WalletResponse.EntryPage getEntries(
            Long userId,
            int page,
            int pageSize
    );
}