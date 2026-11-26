package org.example.dto;

import org.example.entity.ReturnRequest;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

public final class ReturnDto {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private ReturnDto() {
    }

    //Record = 数据载体，自动生成构造、get、toString、equals
    public record Item(
            String id,
            String orderId,
            String reason,
            String status,
            String decisionReason,
            //`OffsetDateTime`：带时区偏移的时间
            OffsetDateTime requestedAt,//
            OffsetDateTime reviewedAt,
            OffsetDateTime completedAt
    ) {
        public static Item from(ReturnRequest request) {
            //把数据库查出来的实体 ReturnRequest → 转成前端要用的 Item
            return new Item(
                    request.getId().toString(),
                    request.getOrderId().toString(),
                    request.getReason(),
                    request.getStatus(),
                    request.getDecisionReason(),
                    //把 LocalDateTime（无时区）转 OffsetDateTime（带时区）
                    time(request.getRequestedAt()),
                    time(request.getReviewedAt()),
                    time(request.getCompletedAt())
            );
        }
    }

    public record Page(
            int page,
            int pageSize,
            long total,
            List<Item> items
    ) {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null
                ? null
                : value.atZone(ZONE).toOffsetDateTime();
    }
}