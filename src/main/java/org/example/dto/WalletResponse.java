package org.example.dto;

import org.example.entity.WalletEntries;
import org.example.entity.Wallets;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

public final class WalletResponse {

    private WalletResponse() {}

    private static String money(BigDecimal value) {
        return value.setScale(2).toPlainString();
    }

    public record Summary(
            String balance,
            String frozenAmount,
            String availableBalance,
            long points
    ) {
        public static Summary from(Wallets wallet) {
            BigDecimal available = wallet.getBalance()
                    .subtract(wallet.getFrozenAmount());

            return new Summary(
                    money(wallet.getBalance()),
                    money(wallet.getFrozenAmount()),
                    money(available),
                    wallet.getPoints()
            );
        }
    }

    public record Entry(
            String id,
            String orderId,
            String type,
            String balanceDelta,
            String frozenDelta,
            long pointsDelta,
            String balanceAfter,
            String frozenAfter,
            long pointsAfter,
            OffsetDateTime createdAt
    ) {
        public static Entry from(WalletEntries entry) {
            return new Entry(
                    entry.getId().toString(),
                    entry.getOrderId() == null ? null : entry.getOrderId().toString(),
                    entry.getType(),
                    money(entry.getBalanceDelta()),
                    money(entry.getFrozenDelta()),
                    entry.getPointsDelta(),
                    money(entry.getBalanceAfter()),
                    money(entry.getFrozenAfter()),
                    entry.getPointsAfter(),
                    entry.getCreatedAt()
                            .atZone(ZoneId.of("Asia/Shanghai"))
                            .toOffsetDateTime()
            );
        }
    }

    public record EntryPage(
            int page,
            int pageSize,
            long total,
            List<Entry> items
    ) {}
}