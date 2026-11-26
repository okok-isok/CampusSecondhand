package org.example.service.impl;

import org.example.dto.ReturnDto;
import org.example.entity.*;
import org.example.mapper.*;
import org.example.service.ReturnService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class ReturnServiceImpl implements ReturnService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final BigDecimal MAX_MONEY =
            new BigDecimal("9999999999.99");

    private static final long MAX_POINTS = 9007199254740991L;

    private final ReturnRequestMapper returnMapper;
    private final ReturnSupportMapper supportMapper;
    private final OrderMapper orderMapper;
    private final UsersMapper usersMapper;
    private final WalletsMapper walletsMapper;
    private final WalletEntriesMapper entriesMapper;

    public ReturnServiceImpl(
            ReturnRequestMapper returnMapper,
            ReturnSupportMapper supportMapper,
            OrderMapper orderMapper,
            UsersMapper usersMapper,
            WalletsMapper walletsMapper,
            WalletEntriesMapper entriesMapper) {

        this.returnMapper = returnMapper;
        this.supportMapper = supportMapper;
        this.orderMapper = orderMapper;
        this.usersMapper = usersMapper;
        this.walletsMapper = walletsMapper;
        this.entriesMapper = entriesMapper;
    }

    /**
     * 买家申请退货。
     * 此时不退款，也不改变卖家钱包，资金继续保持冻结。
     */
    @Override
    @Transactional
    public ReturnDto.Item requestReturn(
            Long userId,
            Long orderId,
            String reason) {

        checkUser(userId);
        checkText(reason, 500, "退货原因");

        // 同一订单的收货、申请退货、退款等操作应统一先锁订单。
        Order order = requireOrder(orderId);

        if (!Objects.equals(order.getBuyerId(), userId)) {
            throw error(404, "订单不存在");
        }

        if (returnMapper.lockByOrderId(orderId) != null) {
            throw error(409, "该订单已经申请过退货");
        }

        if (!"COMPLETED".equals(order.getStatus())
                || order.getReceivedAt() == null) {
            throw error(409, "只有已确认收货的订单可以申请退货");
        }

        LocalDateTime now = now();

        // 恰好等于 receivedAt + 24 小时时允许申请。
        if (now.isAfter(order.getReceivedAt().plusHours(24))) {
            throw error(422, "已超过确认收货后的 24 小时退货期限");
        }

        if (now.isBefore(order.getReceivedAt())) {
            throw error(409, "订单收货时间异常");
        }

        /*
         * rewardsGrantedAt 表示奖励已经发放且冻结资金已经解除。
         * 正常业务不应在退货窗口内出现这种情况。
         */
        if (order.getRewardsGrantedAt() != null) {
            throw error(409, "该订单已完成资金解冻，不能申请退货");
        }

        ReturnRequest request = new ReturnRequest();
        request.setOrderId(orderId);
        request.setReason(reason);
        request.setStatus("PENDING");
        request.setRequestedAt(now);

        requireOne(returnMapper.insert(request));

        order.setStatus("RETURNING");
        requireOne(orderMapper.updateById(order));

        return ReturnDto.Item.from(request);//实体转 DTO 返回给 Controller
    }

    @Override
    @Transactional(readOnly = true)
    //分页查询退货
    public ReturnDto.Page listReturns(
            Long userId,
            String side,
            String status,
            int page,
            int pageSize) {

        checkUser(userId);

        if (!"BUYER".equals(side) && !"SELLER".equals(side)) {
            throw error(400, "side 必须为 BUYER 或 SELLER");
        }

        if (status != null && !Set.of(
                "PENDING", "APPROVED", "REJECTED", "COMPLETED"
        ).contains(status)) {
            throw error(400, "status 参数错误");
        }

        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw error(400, "page 至少为 1，pageSize 必须在 1 到 100 之间");
        }

        long total = returnMapper.countVisible(userId, side, status);
        long offset = ((long) page - 1) * pageSize;

        List<ReturnDto.Item> items = returnMapper.findVisible(
                        userId, side, status, pageSize, offset)
                .stream()
                .map(ReturnDto.Item::from)
                .toList();

        return new ReturnDto.Page(page, pageSize, total, items);
    }

    /**
     * 卖家审核：
     * 同意不立即退款。
     * 拒绝则将订单恢复为 COMPLETED，但不重置 receivedAt。
     */
    @Override
    @Transactional
    public ReturnDto.Item decideReturn(
            Long userId,
            Long returnId,
            boolean approved,
            String reason) {

        checkUser(userId);

        if (reason != null) {
            checkText(reason, 255, "审核理由");
        }
        if (!approved && reason == null) {
            throw error(400, "拒绝退货必须填写理由");
        }

        ReturnRequest snapshot = requireReturn(returnId);//查退货申请
        Order order = requireOrder(snapshot.getOrderId());//锁订单

        // 固定顺序：订单 → 退货申请 → 商品。
        ReturnRequest request = returnMapper.lockById(returnId);
        Product product = requireProduct(order.getProductId());

        checkSeller(product, userId);

        /*
         * 已审核时根据首次决定返回。
         * COMPLETED 表明之前已经同意，之后又完成了退款。
         *
         * 重复相同决定不会覆盖首次审核时间和说明。
         */
        if (!"PENDING".equals(request.getStatus())) {
            boolean originallyApproved =
                    "APPROVED".equals(request.getStatus())
                            || "COMPLETED".equals(request.getStatus());

            if (originallyApproved == approved) {
                return ReturnDto.Item.from(request);
            }

            throw error(409, "该退货已经审核，不能更改决定");
        }

        //RETURNING退货中
        if (!"RETURNING".equals(order.getStatus())) {
            throw error(409, "订单状态不允许审核退货");
        }

        request.setStatus(approved ? "APPROVED" : "REJECTED");
        request.setDecisionReason(reason);
        request.setReviewedAt(now());

        requireOne(returnMapper.updateById(request));

        if (!approved) {
            order.setStatus("COMPLETED");
            requireOne(orderMapper.updateById(order));
        }

        return ReturnDto.Item.from(request);
    }

    /**
     * 卖家确认收到退货：
     * 扣回卖家净货款、退买家实付和积分、恢复库存。
     * 所有操作在一个事务中完成。
     */
    @Override
    @Transactional
    public ReturnDto.Item receiveReturn(
            Long userId,
            Long returnId) {

        checkUser(userId);

        ReturnRequest snapshot = requireReturn(returnId);
        Order order = requireOrder(snapshot.getOrderId());
        ReturnRequest request = returnMapper.lockById(returnId);
        Product product = requireProduct(order.getProductId());

        checkSeller(product, userId);

        // 重复确认直接返回，不再退款、不再恢复库存。
        if ("COMPLETED".equals(request.getStatus())) {
            return ReturnDto.Item.from(request);
        }

        if (!"APPROVED".equals(request.getStatus())
                || !"RETURNING".equals(order.getStatus())) {
            throw error(409, "只有已同意的退货才能确认收货");
        }

        if (order.getRewardsGrantedAt() != null) {
            throw error(409, "订单资金已解冻，请检查订单资金状态");
        }

        Long buyerId = order.getBuyerId();
        Long sellerId = product.getSellerId();

        if (buyerId.equals(sellerId)) {
            throw error(409, "订单买卖双方数据异常");
        }

        /*
         * 两个钱包按用户 ID 升序锁定。
         * 避免两个退款事务按相反顺序锁钱包。
         * **钱包固定顺序锁！！经典并发死锁方案**
         * 买家 id、卖家 id，小的先锁，大的后锁；永远不会出现 A 先锁买家、B 先锁卖家互相等待死锁
         */
        Long firstId = Math.min(buyerId, sellerId);
        Long secondId = Math.max(buyerId, sellerId);

        Wallets first = walletsMapper.lockByUserId(firstId);
        Wallets second = walletsMapper.lockByUserId(secondId);

        if (first == null || second == null) {
            throw error(409, "买家或卖家钱包不存在");
        }

        Wallets buyer = buyerId.equals(firstId) ? first : second;
        Wallets seller = sellerId.equals(firstId) ? first : second;

        BigDecimal refund = order.getCashAmount();
        BigDecimal sellerIncome =
                order.getCashAmount().subtract(order.getFeeAmount());

        /*
         * 这部分资金应在确认收货时到账并冻结。
         * 不能拿其他可用余额替代应冻结的货款。
         */
        if (seller.getBalance().compareTo(sellerIncome) < 0
                || seller.getFrozenAmount().compareTo(sellerIncome) < 0) {
            throw error(409, "卖家冻结货款不足，请检查确认收货结算记录");
        }

        BigDecimal buyerBalance = buyer.getBalance().add(refund);

        if (buyerBalance.compareTo(MAX_MONEY) > 0) {
            throw error(409, "退款后买家余额超出数据库范围");
        }

        long points = order.getPointsUsed();

        if (points > MAX_POINTS
                || buyer.getPoints() > MAX_POINTS - points) {
            throw error(409, "退还积分后超过接口允许范围");
        }

        seller.setBalance(seller.getBalance().subtract(sellerIncome));
        seller.setFrozenAmount(
                seller.getFrozenAmount().subtract(sellerIncome));

        buyer.setBalance(buyerBalance);
        buyer.setPoints(buyer.getPoints() + points);

        requireOne(walletsMapper.updateById(seller));
        requireOne(walletsMapper.updateById(buyer));

        /*
         * 卖家流水：撤销原来的净货款入账和冻结。
         * 买家流水：退实付金额并退回抵扣积分。
         */
        //`.negate()` → 变成负数
        saveEntry(
                seller, order.getId(), "SETTLEMENT_REVERSAL",
                "return:seller:" + order.getId(),
                sellerIncome.negate(), sellerIncome.negate(), 0L);

        saveEntry(
                buyer, order.getId(), "REFUND",
                "return:buyer:" + order.getId(),
                refund, BigDecimal.ZERO, points);

        requireOne(supportMapper.restoreStock(
                product.getId(), order.getQuantity()));

        order.setStatus("REFUNDED");
        requireOne(orderMapper.updateById(order));

        request.setStatus("COMPLETED");
        request.setCompletedAt(now());
        requireOne(returnMapper.updateById(request));

        return ReturnDto.Item.from(request);
    }

    private void saveEntry(
            Wallets wallet,
            Long orderId,
            String type,
            String eventKey,
            BigDecimal balanceDelta,
            BigDecimal frozenDelta,
            long pointsDelta) {

        WalletEntries entry = new WalletEntries();
        entry.setUserId(wallet.getUserId());
        entry.setOrderId(orderId);
        entry.setEventKey(eventKey);
        entry.setType(type);

        entry.setBalanceDelta(balanceDelta);
        entry.setFrozenDelta(frozenDelta);
        entry.setPointsDelta(pointsDelta);

        // after 必须保存该笔退款完成后的钱包快照。
        entry.setBalanceAfter(wallet.getBalance());
        entry.setFrozenAfter(wallet.getFrozenAmount());
        entry.setPointsAfter(wallet.getPoints());

        requireOne(entriesMapper.insert(entry));
    }

    private void checkUser(Long userId) {
        Users user = usersMapper.selectById(userId);

        if (user == null || user.getDeletedAt() != null) {
            throw error(401, "账号不存在或已停用，请重新登录");
        }

        boolean validRole = "USER".equals(user.getRole())
                || "MERCHANT".equals(user.getRole());

        if (!validRole || !"APPROVED".equals(user.getAuditStatus())) {
            throw error(403, "当前账号不能操作退货");
        }
    }

    private Order requireOrder(Long id) {
        Order order = supportMapper.lockOrder(id);
        if (order == null) {
            throw error(404, "订单不存在");
        }
        return order;
    }

    private ReturnRequest requireReturn(Long id) {
        ReturnRequest request = returnMapper.selectById(id);
        if (request == null) {
            throw error(404, "退货申请不存在");
        }
        return request;
    }

    private Product requireProduct(Long id) {
        Product product = supportMapper.lockProduct(id);
        if (product == null) {
            throw error(404, "商品不存在");
        }
        return product;
    }

    private void checkSeller(Product product, Long userId) {
        if (!Objects.equals(product.getSellerId(), userId)) {
            throw error(404, "退货申请不存在");
        }
    }

    private void checkText(String text, int max, String field) {
        if (text == null || text.isBlank() || text.length() > max) {
            throw error(400, field + "不能为空，且最多 " + max + " 个字符");
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(ZONE).truncatedTo(ChronoUnit.MILLIS);
    }

    private void requireOne(int rows) {
        if (rows != 1) {
            throw error(409, "退货数据发生变化，请刷新后重试");
        }
    }

    private ResponseStatusException error(int status, String message) {
        return new ResponseStatusException(
                HttpStatus.valueOf(status), message);
    }
}