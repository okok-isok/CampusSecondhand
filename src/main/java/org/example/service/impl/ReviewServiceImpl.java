package org.example.service.impl;

import org.example.dto.ReviewDto;
import org.example.entity.Order;
import org.example.entity.Product;
import org.example.entity.Review;
import org.example.entity.Users;
import org.example.mapper.ProductMapper;
import org.example.mapper.ReviewMapper;
import org.example.mapper.UsersMapper;
import org.example.service.ReviewService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

@Service
public class ReviewServiceImpl implements ReviewService {

    private static final String BUYER_TO_SELLER = "BUYER_TO_SELLER";
    private static final String SELLER_TO_BUYER = "SELLER_TO_BUYER";

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final Set<String> REVIEWABLE_STATUSES = Set.of(
            "COMPLETED", "RETURNING", "REFUNDED"
    );
    // Set.of：创建只读集合，哪些订单状态允许评价：已完成、退货中、退款完成

    private final ReviewMapper reviewMapper;
    private final ProductMapper productMapper;
    private final UsersMapper usersMapper;

    public ReviewServiceImpl(
            ReviewMapper reviewMapper,
            ProductMapper productMapper,
            UsersMapper usersMapper) {
        this.reviewMapper = reviewMapper;
        this.productMapper = productMapper;
        this.usersMapper = usersMapper;
    }

    @Override
    @Transactional
    public ReviewDto.Item create(
            Long userId,
            Long orderId,
            ReviewDto.Input input) {

        Users actor = requireUser(userId);
        validateInput(input);

        // 锁订单，避免同一个订单的并发提交绕过重复检查。
        Order order = reviewMapper.lockOrder(orderId);

        if (order == null) {
            throw error(HttpStatus.NOT_FOUND, "订单不存在");
        }

        Product product = productMapper.selectById(order.getProductId());

        if (product == null) {
            throw error(HttpStatus.NOT_FOUND, "商品不存在");
        }

        // 判断当前登录人是买家还是卖家
        boolean buyer = actor.getId().equals(order.getBuyerId());
        boolean seller = actor.getId().equals(product.getSellerId());

        // 管理员也不能代替买卖双方提交评价。
        if (!buyer && !seller) {
            throw error(HttpStatus.NOT_FOUND, "订单不存在或无权访问");
        }

        if (buyer && seller) {
            // 自己买自己的商品，不能评价
            throw error(HttpStatus.CONFLICT, "订单买卖双方不能为同一用户");
        }

        if (!REVIEWABLE_STATUSES.contains(order.getStatus())
                || order.getReceivedAt() == null) {
            throw error(HttpStatus.CONFLICT, "订单尚未确认收货，不能评价");
        }

        // 评价方向由订单关系决定，不相信客户端传入的身份。
        String direction = buyer ? BUYER_TO_SELLER : SELLER_TO_BUYER;

        if (buyer && input.serviceRating() == null) {
            throw error(HttpStatus.BAD_REQUEST, "买家评价必须填写 serviceRating");
        }

        if (!buyer && input.serviceRating() != null) {
            throw error(HttpStatus.BAD_REQUEST, "卖家评价不能提交 serviceRating");
        }

        if (reviewMapper.countExisting(orderId, direction) > 0) {
            throw error(HttpStatus.CONFLICT, "该订单当前方向已经评价，不能重复提交");
        }

        Review review = new Review();
        review.setOrderId(orderId);
        review.setDirection(direction);
        review.setRating(input.rating());
        review.setServiceRating(input.serviceRating());
        review.setContent(input.content());

        // 与数据库 DATETIME(3) 的毫秒精度保持一致。
        review.setCreatedAt(
                LocalDateTime.now(ZONE).truncatedTo(ChronoUnit.MILLIS)
        );

        if (reviewMapper.insert(review) != 1) {
            throw new IllegalStateException("评价保存失败");
        }

        return toItem(
                review,
                actor.getName(),
                actor.getRole(),
                actor.getShopName()
        );
    }

    @Override
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ)
    public ReviewDto.Page listProductReviews(
            Long viewerId,
            Long productId,
            int page,
            int pageSize) {

        validatePage(page, pageSize);

        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw error(HttpStatus.NOT_FOUND, "商品不存在");
        }

        // 匿名用户可读审核通过的商品。
        if (!"APPROVED".equals(product.getStatus())) {
            Users viewer = findActiveUser(viewerId);

            boolean visible = viewer != null
                    && (viewer.getId().equals(product.getSellerId())
                    || "ADMIN".equals(viewer.getRole())
                    || reviewMapper.hasBought(viewer.getId(), productId));

            if (!visible) {
                // 不泄露不可见商品是否存在。
                throw error(HttpStatus.NOT_FOUND, "商品不存在");
            }
        }

        long total = reviewMapper.countReviews(true, productId);

        return new ReviewDto.Page(
                page,
                pageSize,
                total,
                listItems(true, productId, page, pageSize)
        );
    }

    @Override
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ)
    public ReviewDto.BuyerPage listBuyerReviews(
            Long viewerId,
            Long buyerId,
            int page,
            int pageSize) {

        validatePage(page, pageSize);
        Users viewer = requireUser(viewerId);

        Users target = findActiveUser(buyerId);
        if (target == null) {
            throw error(HttpStatus.NOT_FOUND, "用户不存在");
        }

        boolean allowed = viewer.getId().equals(buyerId)
                || "ADMIN".equals(viewer.getRole())
                || reviewMapper.hasTrade(viewer.getId(), buyerId);

        if (!allowed) {
            throw error(HttpStatus.FORBIDDEN, "无权查看该买家收到的评价");
        }

        long total = reviewMapper.countReviews(false, buyerId);
        long positive = reviewMapper.countPositive(false, buyerId);

        // 没有评价时返回 null，而不是虚构为 0% 或 100%。
        // 必须按全部评价计算，不能只计算当前页。
        Double positiveRate = total == 0
                ? null
                : (double) positive / total;

        return new ReviewDto.BuyerPage(
                page,
                pageSize,
                total,
                listItems(false, buyerId, page, pageSize),
                positiveRate
        );
    }

    private List<ReviewDto.Item> listItems(
            boolean productScope,
            Long targetId,
            int page,
            int pageSize) {

        // 先转为 long 再乘，避免 int 乘法溢出。
        long offset = ((long) page - 1) * pageSize;

        return reviewMapper.findPage(
                        productScope, targetId, offset, pageSize)
                .stream()
                .map(row -> toItem(
                        row,
                        row.getReviewerName(),
                        row.getReviewerRole(),
                        row.getReviewerShopName()
                ))
                .toList();
        // stream()：把List变成流；map：循环每一个Row，调用toItem转成Item；toList收集成新List
        // row -> toItem(...) Lambda表达式，等价于循环
    }

    private ReviewDto.Item toItem(
            Review review,
            String name,
            String role,
            String shopName) {

        return new ReviewDto.Item(
                review.getId().toString(),
                review.getDirection(),
                displayName(name, role, shopName),
                review.getRating(),
                review.getServiceRating(),
                review.getContent(),
                review.getCreatedAt()
                        .atZone(ZONE)
                        .toOffsetDateTime()
        );
    }

    private String displayName(String name, String role, String shopName) {
        // 商家展示店铺名；个人姓名脱敏。
        if ("MERCHANT".equals(role)
                && shopName != null
                && !shopName.isBlank()) {
            return shopName;
        }

        if (name == null || name.isBlank()) {
            return "匿名用户";
        }

        // 按 Unicode 字符截取，避免截断特殊字符。
        int end = name.offsetByCodePoints(0, 1);
        return name.substring(0, end) + "**";
    }

    private Users findActiveUser(Long userId) {
        if (userId == null) {
            return null;
        }

        Users user = usersMapper.selectById(userId);
        if (user == null || user.getDeletedAt() != null) {
            return null;
        }

        return user;
    }

    private Users requireUser(Long userId) {
        Users user = findActiveUser(userId);

        if (user == null) {
            throw error(HttpStatus.UNAUTHORIZED, "请重新登录");
        }

        return user;
    }

    private void validateInput(ReviewDto.Input input) {
        if (input == null
                || input.rating() == null
                || input.rating() < 1
                || input.rating() > 5) {
            throw error(HttpStatus.BAD_REQUEST, "rating 必须是 1～5 的整数");
        }

        if (input.serviceRating() != null
                && (input.serviceRating() < 1 || input.serviceRating() > 5)) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "serviceRating 必须是 1～5 的整数");
        }

        if (input.content() == null) {
            throw error(HttpStatus.BAD_REQUEST, "content 必填");
        }

        // 对应 OpenAPI 的 minLength/maxLength，不擅自修改用户原文。
        int length = input.content().codePointCount(0, input.content().length());
        if (length < 1 || length > 1000) {
            throw error(HttpStatus.BAD_REQUEST, "content 长度必须是 1～1000 个字符");
        }
    }

    private void validatePage(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "page 至少为 1，pageSize 必须在 1～100 之间");
        }
    }

    private ResponseStatusException error(
            HttpStatus status,
            String message) {
        return new ResponseStatusException(status, message);
    }
}