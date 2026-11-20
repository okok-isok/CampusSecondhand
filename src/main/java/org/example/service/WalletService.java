package org.example.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.example.dto.WalletResponse;
import org.example.entity.WalletEntries;
import org.example.entity.Wallets;
import org.example.mapper.WalletEntriesMapper;
import org.example.mapper.WalletsMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class WalletService {

    private final WalletsMapper walletsMapper;
    private final WalletEntriesMapper entriesMapper;

    public WalletService(WalletsMapper walletsMapper,
                         WalletEntriesMapper entriesMapper) {
        this.walletsMapper = walletsMapper;
        this.entriesMapper = entriesMapper;
    }

    public WalletResponse.Summary getWallet(long userId) {
        Wallets wallet = walletsMapper.selectById(userId);
        if (wallet == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "钱包不存在");
        }
        return WalletResponse.Summary.from(wallet);
    }

    @Transactional(readOnly = true)
    public WalletResponse.EntryPage getEntries(long userId, int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "page 至少为 1，pageSize 必须在 1 到 100 之间");
        }

        long total = entriesMapper.selectCount(
                Wrappers.<WalletEntries>lambdaQuery()
                        .eq(WalletEntries::getUserId, userId)
        );

        long offset = ((long) page - 1) * pageSize;
        List<WalletResponse.Entry> items = entriesMapper.findPage(userId, pageSize, offset)
                .stream()
                .map(WalletResponse.Entry::from)
                .toList();

        return new WalletResponse.EntryPage(page, pageSize, total, items);
    }
}