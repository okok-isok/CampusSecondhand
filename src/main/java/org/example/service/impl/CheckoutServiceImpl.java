package org.example.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.example.dto.CheckoutDto;
import org.example.entity.*;
import org.example.mapper.*;
import org.example.service.CheckoutService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class CheckoutServiceImpl implements CheckoutService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    // 数据库金额为 DECIMAL(12,2)。
    private static final BigDecimal MAX_MONEY =
            new BigDecimal("9999999999.99");

    private final UsersMapper usersMapper;
    private final CartItemMapper cartItemMapper;
    private final CheckoutMapper checkoutMapper;
    private final CheckoutBatchMapper batchMapper;
    private final OrderMapper orderMapper;
    private final ProductMapper productMapper;
    private final WalletsMapper walletsMapper;
    private final WalletEntriesMapper entriesMapper;
    private final ObjectMapper objectMapper;

    public CheckoutServiceImpl(
            UsersMapper usersMapper,
            CartItemMapper cartItemMapper,
            CheckoutMapper checkoutMapper,
            CheckoutBatchMapper batchMapper,
            OrderMapper orderMapper,
            ProductMapper productMapper,
            WalletsMapper walletsMapper,
            WalletEntriesMapper entriesMapper,
            ObjectMapper objectMapper) {

        this.usersMapper = usersMapper;
        this.cartItemMapper = cartItemMapper;
        this.checkoutMapper = checkoutMapper;
        this.batchMapper = batchMapper;
        this.orderMapper = orderMapper;
        this.productMapper = productMapper;
        this.walletsMapper = walletsMapper;
        this.entriesMapper = entriesMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 保存本次结算计算需要的数据。
     * points 在比例分摊后填入。
     */
    private static class Line {
        CartItem cart;
        Product product;
        CheckoutDto.Item input;
        BigDecimal gross;
        BigDecimal feeRate;
        long points;
    }

    @Override
    @Transactional
    public CheckoutDto.Outcome checkout(
            Long buyerId,
            String idempotencyKey,
            CheckoutDto.Input input) {

        if (idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > 64) {
            throw error(400, "Idempotency-Key 必须为 1 到 64 个字符");
        }

        /*
         * 与购物车写操作一样，先锁买家用户行。
         * 同一买家的两次请求会依次处理。
         */
        Users buyer = usersMapper.lockById(buyerId);
        if (!canTrade(buyer)) {//判断用户审核状态、角色，能不能交易
            throw error(403, "仅审核通过的普通用户或商家可以结算");
        }

        String hash = requestHash(input);
        //把输入的 input，生成 sha256 哈希字符串
        // 用来**幂等校验辅助**

        CheckoutBatch previous = batchMapper.selectOne(
                //根据 buyerId + idempotencyKey，查有没有已经存在的结算批次
                Wrappers.<CheckoutBatch>lambdaQuery()//用来拼 SQL where 条件，不用手写字符串字段名，不容易写错
                        .eq(CheckoutBatch::getBuyerId, buyerId)
                        .eq(CheckoutBatch::getIdempotencyKey, idempotencyKey)
        );

        /*
         * 一定先查幂等结果！
         * 成功结算后购物车项已经删除，重试不能再去查询购物车。
         */
        if (previous != null) {
            if (!previous.getRequestHash().equals(hash)) {
                throw error(409, "同一幂等键不能用于不同结算请求");
            }

            return new CheckoutDto.Outcome(false, originalResult(previous));
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        //`.truncatedTo(ChronoUnit.MILLIS)`：截断到毫秒，把微秒、纳秒清零，
        // 避免时间精度不一致导致 hash 不一样
        LocalDateTime createdAt = LocalDateTime.ofInstant(now, ZONE);
        //把 UTC 时间，转成你指定时区（Asia/Shanghai）的本地日期时间

        List<Line> lines = new ArrayList<>();//存每一个商品中间数据
        Set<Long> productIds = new HashSet<>();//防止同一个商品在本次结算重复选

        for (CheckoutDto.Item item : input.items()) {
            CartItem cart = checkoutMapper.lockCart(item.cartItemId(), buyerId);

            if (cart == null) {
                throw error(404, "购物车项不存在");
            }

            if (cart.getQuantity() == null || cart.getQuantity() < 1) {
                throw error(409, "购物车数量无效");
            }

            if (!productIds.add(cart.getProductId())) {
                throw error(400, "不能重复结算同一商品");
            }

            if (!item.meetingAt().isAfter(now)
                    || item.meetingAt().isAfter(now.plus(7, ChronoUnit.DAYS))) {
                throw error(422, "交易时间必须晚于当前时间且不超过下单后 7 天");
            }

            Line line = new Line();
            line.cart = cart;
            line.input = item;
            lines.add(line);
        }

        // 多商品结算采用固定锁定顺序，降低并发死锁概率。
        // 防止数据库死锁！
        // 例子：
        //请求 A：同时买商品 1、商品 2 → 先锁 1，再锁 2
        //请求 B：同时买商品 2、商品 1 → 如果不排序，先锁 2，再锁 1
        lines.sort(Comparator.comparing(line -> line.cart.getProductId()));

        BigDecimal total = BigDecimal.ZERO.setScale(2);

        for (Line line : lines) {
            Product product = cartItemMapper.lockProduct(
                    line.cart.getProductId());

            if (product == null || !"APPROVED".equals(product.getStatus())) {
                throw error(409, "商品不存在、已下架或尚未审核通过");
            }

            if (product.getSellerId().equals(buyerId)) {
                throw error(422, "不能购买自己出售的商品");
            }

            /*
             * 锁卖家，读取当前审核状态和商家等级。
             * 费率按本次读取的等级保存到订单。
             */
            Users seller = usersMapper.lockById(product.getSellerId());
            if (!canTrade(seller)) {
                throw error(409, "卖家当前不可交易");
            }

            if (product.getSalePrice()
                    .compareTo(line.input.expectedUnitPrice()) != 0) {
                throw error(409, "PRICE_CHANGED");
            }

            if (product.getStock() < line.cart.getQuantity()) {
                throw error(409, "商品库存不足");
            }

            line.product = product;
            line.feeRate = rateOf(seller);
            line.gross = product.getSalePrice()//gross：这个商品的小计总价 = 单价 × 数量
                    .multiply(BigDecimal.valueOf(line.cart.getQuantity()))//BigDecimal 乘法
                    .setScale(2);

            if (line.gross.compareTo(MAX_MONEY) > 0) {
                throw error(422, "单笔订单金额超出数据库范围");
            }

            total = total.add(line.gross);
        }

        /*
         * CheckoutResult.cashAmount 使用接口文档的 Money 类型。
         * 此处限制批次商品总额，保证响应与资金计算均在规定范围。
         */
        if (total.compareTo(MAX_MONEY) > 0) {
            throw error(422, "本次结算总金额过大，请分批结算");
        }

        Wallets wallet = walletsMapper.lockByUserId(buyerId);
        if (wallet == null) {
            throw error(404, "买家钱包不存在");
        }

        long points = input.pointsToUse();

        if (points > wallet.getPoints()) {
            throw error(409, "积分不足");
        }

        // 每 1 积分抵 1 分，积分不能超过本次商品金额对应的分数。
        long totalCents = total.movePointRight(2).longValueExact();//BigDecimal → long，严格转换
        if (points > totalCents) {
            throw error(422, "抵扣积分不能超过本次商品总金额");
        }

        allocatePoints(lines, points, totalCents);

        BigDecimal cashTotal = total.subtract(
                BigDecimal.valueOf(points, 2));//小数点后面保留 2 位

        BigDecimal available = wallet.getBalance()
                .subtract(wallet.getFrozenAmount());

        if (available.compareTo(cashTotal) < 0) {
            throw error(409, "可用余额不足");
        }

        CheckoutBatch batch = new CheckoutBatch();
        batch.setBuyerId(buyerId);
        batch.setIdempotencyKey(idempotencyKey);//幂等键，前端自己生成传给后端
        batch.setRequestHash(hash);//这次请求内容的指纹（sha256）
        batch.setCreatedAt(createdAt);

        requireOne(batchMapper.insert(batch));

        for (Line line : lines) {
            BigDecimal cash = line.gross.subtract(//这个商品扣完积分之后的现金
                    BigDecimal.valueOf(line.points, 2));

            BigDecimal fee = cash.multiply(line.feeRate)//手续费（实付现金 × 费率，四舍五入）
                    .setScale(2, RoundingMode.HALF_UP);//HALF_UP：四舍五入

            requireOne(checkoutMapper.deductStock(
                    line.product.getId(), line.cart.getQuantity()));

            Order order = new Order();
            order.setCheckoutId(batch.getId());
            order.setBuyerId(buyerId);
            order.setProductId(line.product.getId());
            order.setProductName(line.product.getName());
            order.setUnitPrice(line.product.getSalePrice());
            order.setQuantity(line.cart.getQuantity());
            order.setPointsUsed(line.points);
            order.setCashAmount(cash);
            order.setFeeRate(line.feeRate);
            order.setFeeAmount(fee);
            order.setStatus("PLACED");
            order.setMeetingAt(LocalDateTime.ofInstant(
                    line.input.meetingAt(), ZONE));
            order.setMeetingPlace(line.input.meetingPlace());
            order.setCreatedAt(createdAt);

            requireOne(orderMapper.insert(order));

            /*
             * 逐单更新内存余额和积分，写每一笔流水的 after 快照。
             * 事务结束前再将钱包最终余额保存到数据库。
             */
            wallet.setBalance(wallet.getBalance().subtract(cash));
            wallet.setPoints(wallet.getPoints() - line.points);

            WalletEntries entry = new WalletEntries();
            entry.setUserId(buyerId);
            entry.setOrderId(order.getId());
            entry.setEventKey("purchase:" + order.getId());
            entry.setType("PURCHASE");

            entry.setBalanceDelta(cash.negate());
            entry.setFrozenDelta(BigDecimal.ZERO.setScale(2));
            entry.setPointsDelta(-line.points);

            entry.setBalanceAfter(wallet.getBalance());
            entry.setFrozenAfter(wallet.getFrozenAmount());
            entry.setPointsAfter(wallet.getPoints());

            requireOne(entriesMapper.insert(entry));

            requireOne(checkoutMapper.deleteCart(
                    line.cart.getId(), buyerId));
        }

        requireOne(walletsMapper.updateById(wallet));

        return new CheckoutDto.Outcome(true, originalResult(batch));
    }

    /**
     * 按商品金额比例分配整数积分。
     *
     * 先向下取整，剩余积分按商品 ID 升序逐个加 1。
     * lines 已经按商品 ID 排序。
     *
     * 例子：商品 A 10 元（1000 分），商品 B 20 元（2000 分），总 3000 分，用 100 积分
     * 1. A：100 * 1000 /3000 = 33
     * 2. B：100 *2000 /3000 =66
     * 3. allocated=99，remainder=1
     * 4. 循环一次，给第 0 个（商品 id 更小）+1 → A=34，B=66，总和 100
     */
    private void allocatePoints(
            List<Line> lines,
            long totalPoints,
            long totalCents) {

        long allocated = 0;

        for (Line line : lines) {
            long cents = line.gross.movePointRight(2).longValueExact();

            // 乘法使用 BigInteger，避免 long 相乘溢出。
            line.points = BigInteger.valueOf(totalPoints)
                    .multiply(BigInteger.valueOf(cents))
                    .divide(BigInteger.valueOf(totalCents))
                    .longValueExact();

            allocated += line.points;
        }

        long remainder = totalPoints - allocated;

        for (int i = 0; i < remainder; i++) {
            lines.get(i).points++;
        }
    }

    //判断用户：没删除、审核通过、角色是普通用户或者商家
    private boolean canTrade(Users user) {
        return user != null
                && user.getDeletedAt() == null
                && "APPROVED".equals(user.getAuditStatus())
                && ("USER".equals(user.getRole())
                || "MERCHANT".equals(user.getRole()));
    }

    //根据卖家角色 / 等级返回手续费率，普通用户费率 0
    private BigDecimal rateOf(Users seller) {
        if ("USER".equals(seller.getRole())) {
            return new BigDecimal("0.00000");
        }

        Integer level = seller.getMerchantLevel();
        if (level == null) {
            throw error(409, "商家等级未设置");
        }

        return switch (level) {
            case 1 -> new BigDecimal("0.00100");
            case 2 -> new BigDecimal("0.00200");
            case 3 -> new BigDecimal("0.00500");
            case 4 -> new BigDecimal("0.00750");
            case 5 -> new BigDecimal("0.01000");
            default -> throw error(409, "商家等级不合法");
        };
    }

    /**
     * 构造字段顺序固定、购物车项顺序固定的 JSON。
     * meetingAt 使用 Instant 字符串，统一时区表示。
     */
    private String requestHash(CheckoutDto.Input input) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("pointsToUse", input.pointsToUse());

        ArrayNode items = root.putArray("items");
        for (CheckoutDto.Item item : input.items()) {
            ObjectNode node = items.addObject();
            node.put("cartItemId", item.cartItemId().toString());
            node.put("expectedUnitPrice",
                    item.expectedUnitPrice().setScale(2).toPlainString());
            node.put("meetingAt", item.meetingAt().toString());
            node.put("meetingPlace", item.meetingPlace());
        }

        try {
            //**SHA-256 是哈希算法**：输入任意长度的内容，输出固定 32 字节的摘要
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(root.toString().getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(digest);
            //JDK17 自带工具：把字节数组（sha256 算出来的字节）转成 16 进制字符串
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法生成结算请求摘要", ex);
        }
    }

    /**
     * 返回“下单时的结果”，供首次成功和幂等重试共同使用。
     *
     * 后续订单即使已完成或退货，重试结算接口仍返回最初下单结果。
     * 查询订单当前状态，应使用后续 GET /orders 接口。
     */
    private CheckoutDto.Result originalResult(CheckoutBatch batch) {
        List<Order> orders = orderMapper.selectList(
                Wrappers.<Order>lambdaQuery()
                        .eq(Order::getCheckoutId, batch.getId())
                        .orderByAsc(Order::getProductId)
        );

        List<Map<String, Object>> result = new ArrayList<>();
        BigDecimal cashTotal = BigDecimal.ZERO.setScale(2);
        long pointsTotal = 0;

        for (Order order : orders) {
            Product product = productMapper.selectById(order.getProductId());

            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", order.getId().toString());
            view.put("checkoutId", batch.getId().toString());
            view.put("buyerId", order.getBuyerId().toString());
            view.put("sellerId", product.getSellerId().toString());
            view.put("productId", order.getProductId().toString());
            view.put("productName", order.getProductName());
            view.put("unitPrice", money(order.getUnitPrice()));
            view.put("quantity", order.getQuantity());
            view.put("pointsUsed", order.getPointsUsed());
            view.put("cashAmount", money(order.getCashAmount()));
            view.put("feeRate", order.getFeeRate().setScale(5).toPlainString());
            view.put("feeAmount", money(order.getFeeAmount()));
            view.put("sellerIncome",
                    money(order.getCashAmount().subtract(order.getFeeAmount())));

            // 这是原始下单结果，不读取后来改变的订单状态。
            view.put("status", "PLACED");
            view.put("meetingAt", time(order.getMeetingAt()));
            view.put("meetingPlace", order.getMeetingPlace());
            view.put("meetingConfirmedAt", null);
            view.put("receivedAt", null);
            view.put("returnDeadline", null);
            view.put("returnRequest", null);
            view.put("reviews", List.of());
            view.put("createdAt", time(order.getCreatedAt()));

            result.add(view);
            cashTotal = cashTotal.add(order.getCashAmount());
            pointsTotal += order.getPointsUsed();
        }

        return new CheckoutDto.Result(
                batch.getId().toString(),
                money(cashTotal),
                pointsTotal,
                result
        );
    }

    private String money(BigDecimal amount) {
        return amount.setScale(2).toPlainString();
    }

    private OffsetDateTime time(LocalDateTime value) {
        return value.atZone(ZONE).toOffsetDateTime();
    }

    private void requireOne(int rows) {
        if (rows != 1) {
            throw error(409, "结算数据发生变化，请重新确认后重试");
        }
    }

    private ResponseStatusException error(int status, String message) {
        return new ResponseStatusException(
                HttpStatus.valueOf(status), message);
    }
}