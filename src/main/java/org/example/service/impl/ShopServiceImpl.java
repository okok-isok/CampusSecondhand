package org.example.service.impl;
import org.example.service.ShopService;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;
@Service
public class ShopServiceImpl implements ShopService {
    private final JdbcTemplate jdbc;
    public ShopServiceImpl(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public Map<String,Object> get(Long id) {
        var rows=jdbc.queryForList("SELECT role,name,shop_name,merchant_level FROM users WHERE id=? AND deleted_at IS NULL AND audit_status='APPROVED' AND role IN ('USER','MERCHANT')",id);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"店铺不存在");
        var user=rows.get(0);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("sellerId",id.toString()); result.put("sellerType",user.get("role"));
        result.put("displayName","MERCHANT".equals(user.get("role"))?user.get("shop_name"):user.get("name"));
        result.put("merchantLevel",user.get("merchant_level"));
        // 店铺销量与商品销量口径一致；交易额汇总实付金额，并非扣手续费后的卖家净收入。
        var totals=jdbc.queryForMap("SELECT COALESCE(SUM(o.quantity),0) sales,COALESCE(SUM(o.cash_amount),0) amount FROM orders o JOIN products p ON p.id=o.product_id WHERE p.seller_id=? AND o.received_at IS NOT NULL AND o.status<>'REFUNDED'",id);
        result.put("sales",totals.get("sales")); result.put("transactionAmount",new java.math.BigDecimal(totals.get("amount").toString()).setScale(2).toPlainString());
        // 仅统计买家对卖家的服务评价，四星及以上算好评；没有评价时 AVG 返回 null。
        result.put("servicePositiveRate",jdbc.queryForObject("SELECT AVG(CASE WHEN r.service_rating>=4 THEN 1.0 ELSE 0.0 END) FROM reviews r JOIN orders o ON o.id=r.order_id JOIN products p ON p.id=o.product_id WHERE p.seller_id=? AND r.direction='BUYER_TO_SELLER'",Double.class,id));
        return result;
    }
}
