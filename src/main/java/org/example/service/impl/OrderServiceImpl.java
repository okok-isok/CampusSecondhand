package org.example.service.impl;

import org.example.service.OrderService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

@Service
public class OrderServiceImpl implements OrderService {
    private final JdbcTemplate jdbc;
    public OrderServiceImpl(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    // 在事务内使用 FOR UPDATE 锁住订单行，使同一订单的修改、确认和结算串行执行。
    private Map<String, Object> lock(Long id) {
        var rows = jdbc.queryForList("SELECT * FROM orders WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw error(404, "订单不存在");
        return rows.get(0);
    }

    private void buyer(Map<String, Object> order, Long userId) {
        if (userId == null || ((Number) order.get("buyer_id")).longValue() != userId) throw error(403, "仅订单买家可操作");
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> meeting(Long userId, Long id, com.fasterxml.jackson.databind.JsonNode input) {
        var order = lock(id);
        buyer(order, userId);
        if (!"PLACED".equals(order.get("status")) || order.get("meeting_confirmed_at") != null) throw error(409, "当前订单不能修改约定");
        if (input == null || !input.isObject() || input.size() != 2 || !input.path("meetingAt").isTextual()
                || !input.path("meetingPlace").isTextual()) throw error(400, "请提交时间和地点");
        // 将请求中的带时区时间换算成上海本地时间，与数据库时间采用同一口径。
        LocalDateTime at;
        try { at = java.time.OffsetDateTime.parse(input.get("meetingAt").asText()).atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime(); }
        catch (java.time.DateTimeException e) { throw error(400, "时间必须包含时区"); }
        String place = input.get("meetingPlace").asText().trim();
        if (!at.isAfter(LocalDateTime.now(ZoneId.of("Asia/Shanghai"))) || at.isAfter(time(order.get("created_at")).plusDays(7))
                || place.isBlank() || place.length() > 200) throw error(400, "约定时间须在当前时间之后且在下单后7天内，地点须为1至200字");
        jdbc.update("UPDATE orders SET meeting_at=?,meeting_place=? WHERE id=?", at, place, id);
        return get(userId, id);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> confirmMeeting(Long userId, Long id) {
        var order = lock(id);
        Long sellerId = jdbc.queryForObject("SELECT seller_id FROM products WHERE id=?", Long.class, order.get("product_id"));
        if (!Objects.equals(userId, sellerId)) throw error(403, "仅订单卖家可确认约定");
        if (!"PLACED".equals(order.get("status"))) throw error(409, "订单不是待交易状态");
        // 重复确认不覆盖首次确认时间；确认后买家不能再修改约定。
        if (order.get("meeting_confirmed_at") == null) jdbc.update("UPDATE orders SET meeting_confirmed_at=? WHERE id=?", LocalDateTime.now(ZoneId.of("Asia/Shanghai")), id);
        return get(userId, id);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> receipt(Long userId, Long id) {
        var order = lock(id);
        buyer(order, userId);
        // 在持有订单锁时判断是否已收货，重复请求直接返回，避免再次给卖家入账。
        if (order.get("received_at") != null) return get(userId, id);
        if (!"PLACED".equals(order.get("status"))) throw error(409, "订单不是待交易状态");
        Long sellerId = jdbc.queryForObject("SELECT seller_id FROM products WHERE id=?", Long.class, order.get("product_id"));
        // 不同订单也可能属于同一卖家，因此还要锁钱包，避免并发结算覆盖彼此的余额。
        var wallets = jdbc.queryForList("SELECT * FROM wallets WHERE user_id=? FOR UPDATE", sellerId);
        if (wallets.isEmpty()) throw error(409, "卖家钱包不存在");
        var wallet = wallets.get(0);
        // 净收入 = 实付金额 - 手续费；金额使用 BigDecimal，避免浮点误差。
        // 余额与冻结额同时增加，可用余额（余额 - 冻结额）暂不增加，供退货退款使用。
        // 注意：当前尚无到期自动解冻任务，此处不代表资金生命周期已完成。
        BigDecimal income = ((BigDecimal) order.get("cash_amount")).subtract((BigDecimal) order.get("fee_amount"));
        BigDecimal balance = ((BigDecimal) wallet.get("balance")).add(income);
        BigDecimal frozen = ((BigDecimal) wallet.get("frozen_amount")).add(income);
        if (income.signum() < 0 || balance.compareTo(new BigDecimal("9999999999.99")) > 0) throw error(409, "结算金额超出钱包范围");
        jdbc.update("UPDATE wallets SET balance=?,frozen_amount=? WHERE user_id=?", balance, frozen, sellerId);
        // settlement:订单ID 对应唯一结算事件；钱包、流水、订单更新在同一事务中提交或回滚。
        jdbc.update("INSERT INTO wallet_entries(user_id,order_id,event_key,type,balance_delta,frozen_delta,points_delta,balance_after,frozen_after,points_after) VALUES(?,?,?,'SETTLEMENT',?,?,0,?,?,?)",
                sellerId, id, "settlement:" + id, income, income, balance, frozen, wallet.get("points"));
        jdbc.update("UPDATE orders SET status='COMPLETED',received_at=? WHERE id=?", LocalDateTime.now(ZoneId.of("Asia/Shanghai")), id);
        return get(userId, id);
    }

    @Override
    public Map<String, Object> list(Long userId, String side, String status, int page, int pageSize) {
        if (userId == null) throw error(401, "请先登录");
        if (!"BUYER".equals(side) && !"SELLER".equals(side)) throw error(400, "side 必须为 BUYER 或 SELLER");
        if (page < 1 || pageSize < 1 || pageSize > 100) throw error(400, "分页参数不合法");
        // 买家按 buyer_id 查，卖家通过商品的 seller_id 查；用户 ID 来自登录会话。
        // SQL 动态部分只选择固定分支，筛选值使用 ? 参数绑定。
        String where = " FROM orders o JOIN products p ON p.id=o.product_id WHERE "
                + ("BUYER".equals(side) ? "o.buyer_id=?" : "p.seller_id=?");
        List<Object> args = new ArrayList<>();
        args.add(userId);
        if (status != null && !status.isBlank()) {
            if (!Set.of("PLACED", "COMPLETED", "RETURNING", "REFUNDED").contains(status)) throw error(400, "订单状态不合法");
            where += " AND o.status=?";
            args.add(status);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + where, Long.class, args.toArray());
        args.add(pageSize);
        args.add((long) (page - 1) * pageSize);
        var rows = jdbc.queryForList("SELECT o.*,p.seller_id" + where + " ORDER BY o.created_at DESC,o.id DESC LIMIT ? OFFSET ?", args.toArray());
        return Map.of("page", page, "pageSize", pageSize, "total", total,
                "items", rows.stream().map(this::response).toList());
    }

    @Override
    public Map<String, Object> get(Long userId, Long id) {
        if (userId == null) throw error(401, "请先登录");
        if (id == null || id <= 0) throw error(400, "订单 ID 不合法");
        var rows = jdbc.queryForList("SELECT o.*,p.seller_id FROM orders o JOIN products p ON p.id=o.product_id WHERE o.id=? AND (o.buyer_id=? OR p.seller_id=?)", id, userId, userId);
        if (rows.isEmpty()) throw error(404, "订单不存在或无权访问");
        return response(rows.get(0));
    }

    // 使用订单中的名称和价格快照，并补充退货、评价数据供页面决定按钮是否显示。
    private Map<String, Object> response(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String field : List.of("id", "checkout_id", "buyer_id", "seller_id", "product_id", "product_name",
                "unit_price", "quantity", "points_used", "cash_amount", "fee_rate", "fee_amount", "status",
                "meeting_at", "meeting_place", "meeting_confirmed_at", "received_at", "created_at")) {
            result.put(camel(field), value(field, row.get(field)));
        }
        result.put("sellerIncome", ((BigDecimal) row.get("cash_amount")).subtract((BigDecimal) row.get("fee_amount")).setScale(2).toPlainString());
        Object received = row.get("received_at");
        result.put("returnDeadline", received == null ? null : time(received).plusHours(24).atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime());
        var returns = jdbc.queryForList("SELECT id,order_id,reason,status,decision_reason,requested_at,reviewed_at,completed_at FROM return_requests WHERE order_id=?", row.get("id"));
        result.put("returnRequest", returns.isEmpty() ? null : converted(returns.get(0)));
        result.put("reviews", jdbc.queryForList("SELECT id,order_id,direction,rating,service_rating,content,created_at FROM reviews WHERE order_id=? ORDER BY id", row.get("id"))
                .stream().map(this::converted).toList());
        return result;
    }

    private Map<String, Object> converted(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>();
        row.forEach((key, val) -> result.put(camel(key), value(key, val)));
        return result;
    }

    // 大整数 ID、金额按字符串传给浏览器；时间补时区，避免前端精度损失和时间歧义。
    private Object value(String key, Object val) {
        if (val == null) return null;
        if (key.equals("id") || key.endsWith("_id")) return val.toString();
        if (val instanceof BigDecimal number) return number.toPlainString();
        if (val instanceof Timestamp || val instanceof LocalDateTime) return time(val).atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
        return val;
    }

    private LocalDateTime time(Object value) { return value instanceof Timestamp ts ? ts.toLocalDateTime() : (LocalDateTime) value; }
    private String camel(String field) {
        String[] words = field.split("_");
        StringBuilder result = new StringBuilder(words[0]);
        for (int i = 1; i < words.length; i++) result.append(Character.toUpperCase(words[i].charAt(0))).append(words[i].substring(1));
        return result.toString();
    }
    private ResponseStatusException error(int status, String message) { return new ResponseStatusException(HttpStatus.valueOf(status), message); }
}
