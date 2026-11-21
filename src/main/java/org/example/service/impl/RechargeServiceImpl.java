package org.example.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.example.dto.WalletResponse;
import org.example.entity.Users;
import org.example.entity.WalletEntries;
import org.example.entity.Wallets;
import org.example.mapper.UsersMapper;
import org.example.mapper.WalletEntriesMapper;
import org.example.mapper.WalletsMapper;
import org.example.service.RechargeService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
public class RechargeServiceImpl implements RechargeService {

    private static final BigDecimal MAX_BALANCE = new BigDecimal("9999999999.99");

    private final UsersMapper usersMapper;
    private final WalletsMapper walletsMapper;
    private final WalletEntriesMapper entriesMapper;

    public RechargeServiceImpl(UsersMapper usersMapper,
                               WalletsMapper walletsMapper,
                               WalletEntriesMapper entriesMapper) {
        this.usersMapper = usersMapper;
        this.walletsMapper = walletsMapper;
        this.entriesMapper = entriesMapper;
    }

    @Transactional
    @Override
    public RechargeService.Outcome recharge(
            Long adminId,
            Long targetId,
            String key,
            String amountText) {
        if (key == null || key.isBlank() || key.length() > 64) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Idempotency-Key 必须为 1 到 64 个字符");
        }
        if (amountText == null
                || !amountText.matches("(0|[1-9][0-9]{0,9})\\.[0-9]{2}")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "金额必须是保留两位小数的字符串");
        }

        BigDecimal amount = new BigDecimal(amountText);
        if (amount.signum() <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY, "充值金额必须大于 0");
        }

        // 同一管理员的并发重试按顺序处理，并用数据库中的当前角色校验身份。
        Users admin = usersMapper.lockById(adminId);
        if (admin == null || admin.getDeletedAt() != null
                || !"ADMIN".equals(admin.getRole())
                || !"APPROVED".equals(admin.getAuditStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可充值");
        }

        String eventKey = "recharge:" + sha256(adminId + ":" + key);
        String requestHash = sha256(targetId + ":" + amountText);

        WalletEntries previous = entriesMapper.selectOne(
                Wrappers.<WalletEntries>lambdaQuery()
                        .eq(WalletEntries::getEventKey, eventKey)
        );

        if (previous != null) {
            if (!requestHash.equals(previous.getRequestHash())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "同一幂等键已用于其他充值请求");
            }
            return new RechargeService.Outcome(
                    false,
                    WalletResponse.Entry.from(previous));
        }

        Users target = usersMapper.lockById(targetId);
        if (target == null || target.getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "目标用户不存在");
        }
        boolean eligibleRole = "USER".equals(target.getRole())
                || "MERCHANT".equals(target.getRole());
        if (!eligibleRole || !"APPROVED".equals(target.getAuditStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY, "只能给已审核通过的用户或商家充值");
        }

        Wallets wallet = walletsMapper.lockByUserId(targetId);
        if (wallet == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "目标用户的钱包不存在");
        }

        BigDecimal newBalance = wallet.getBalance().add(amount);
        if (newBalance.compareTo(MAX_BALANCE) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "充值后余额超出钱包上限");
        }

        wallet.setBalance(newBalance);
        if (walletsMapper.updateById(wallet) != 1) {
            throw new IllegalStateException("更新钱包失败");
        }

        WalletEntries entry = new WalletEntries();
        entry.setUserId(targetId);
        entry.setOperatorId(adminId);
        entry.setEventKey(eventKey);
        entry.setRequestHash(requestHash);
        entry.setType("RECHARGE");
        entry.setBalanceDelta(amount);
        entry.setFrozenDelta(BigDecimal.ZERO);
        entry.setPointsDelta(0L);
        entry.setBalanceAfter(newBalance);
        entry.setFrozenAfter(wallet.getFrozenAmount());
        entry.setPointsAfter(wallet.getPoints());

        if (entriesMapper.insert(entry) != 1) {
            throw new IllegalStateException("保存充值流水失败");
        }

        WalletEntries saved = entriesMapper.selectById(entry.getId());
        return new RechargeService.Outcome(
                true,
                WalletResponse.Entry.from(saved));
    }

    private static String sha256(String text) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法生成请求摘要", ex);
        }
    }
}
