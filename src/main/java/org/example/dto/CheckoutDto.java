package org.example.dto;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

public final class CheckoutDto {

    private CheckoutDto() {
    }

    // 内部请求对象：已经完成类型和格式检查。
    public record Item(
            Long cartItemId,
            BigDecimal expectedUnitPrice,
            Instant meetingAt,
            String meetingPlace
    ) {
    }

    public record Input(List<Item> items, long pointsToUse) {
    }

    public record Result(
            String checkoutId,
            String cashAmount,
            long pointsUsed,
            List<Map<String, Object>> orders
    ) {
    }

    public record Outcome(boolean created, Result result) {
    }

    public static Input parse(JsonNode body) {
        fields(body, "items", "pointsToUse");
        //检查 body 里面只能有这两个字段

        //校验积分
        JsonNode points = body.get("pointsToUse");

        if (!points.isIntegralNumber()
                || !points.canConvertToLong()
                || points.longValue() < 0
                || points.longValue() > 9007199254740991L) {
            throw bad("pointsToUse 必须是规定范围内的非负整数");
        }

        //购物项
        JsonNode items = body.get("items");
        if (!items.isArray() || items.isEmpty()) {
            throw bad("items 必须是非空数组");
        }

        Set<Long> ids = new HashSet<>();//Set：集合，**不能存重复元素**
        List<Item> result = new ArrayList<>();

        for (JsonNode node : items) {
            fields(node,
                    "cartItemId",
                    "expectedUnitPrice",
                    "meetingAt",
                    "meetingPlace");

            Long id = parseId(text(node, "cartItemId"));
            //`text(node, "cartItemId")`：强制这个字段必须是字符串，不是字符串直接报错

            if (!ids.add(id)) {
                throw bad("cartItemId 不能重复");
            }

            String price = text(node, "expectedUnitPrice");
            if (!price.matches("(0|[1-9][0-9]{0,9})\\.[0-9]{2}")) {
                throw bad("expectedUnitPrice 必须是两位小数的金额字符串");
            }

            Instant meeting;//Instant（UTC 时间）
            try {
                // 要求请求时间包含时区，例如 +08:00。OffsetDateTime：带时区的时间
                meeting = OffsetDateTime.parse(text(node, "meetingAt"))
                        .toInstant();
            } catch (java.time.DateTimeException ex) {
                throw bad("meetingAt 必须是带时区的 ISO 8601 时间");
            }

            String place = text(node, "meetingPlace");
            if (place.isBlank() || place.length() > 200) {
                throw bad("meetingPlace 不能为空，且最多 200 个字符");
            }

            result.add(new Item(id, new BigDecimal(price), meeting, place));
        }

        // 不把前端数组顺序视为业务差异。前端传过来的购物项顺序不管，后端统一按 cartItemId 排序
        result.sort(Comparator.comparing(Item::cartItemId));

        return new Input(List.copyOf(result), points.longValue());
    }

    private static void fields(JsonNode node, String... names) {
        if (node == null || !node.isObject() || node.size() != names.length) {
            throw bad("请求字段缺失或包含未定义字段");
        }

        for (String name : names) {
            if (!node.hasNonNull(name)) {
                throw bad("缺少字段：" + name);
            }
        }
    }

    private static String text(JsonNode node, String field) {
        if (!node.get(field).isTextual()) {
            throw bad(field + " 必须是字符串");
        }
        return node.get(field).textValue();
    }

    private static Long parseId(String text) {
        if (!text.matches("[1-9][0-9]*")) {
            throw bad("cartItemId 必须是正整数字符串");
        }

        try {
            return Long.valueOf(text);
        } catch (NumberFormatException ex) {
            throw bad("cartItemId 超出数据库范围");
        }
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}