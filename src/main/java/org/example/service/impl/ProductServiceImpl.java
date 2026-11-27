package org.example.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.example.dto.ProductDto;
import org.example.entity.Product;
import org.example.entity.ProductImage;
import org.example.entity.Users;
import org.example.mapper.ProductImageMapper;
import org.example.mapper.ProductMapper;
import org.example.mapper.UsersMapper;
import org.example.service.ProductService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.example.mapper.ReviewMapper;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class ProductServiceImpl implements ProductService {

    private Users requireAdmin(Users login) {
        if (login == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        Users current = usersMapper.selectById(login.getId());
        if (current == null || current.getDeletedAt() != null || !"ADMIN".equals(current.getRole())
                || !"APPROVED".equals(current.getAuditStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅有效管理员可以审核商品");
        }
        return current;
    }

    @Override
    // 管理员列表可查看待审核等非公开状态；普通浏览列表仍只展示审核通过的商品。
    public ProductDto.ProductPage adminList(Users login, String status, int page, int pageSize) {
        Users admin = requireAdmin(login);
        validatePage(page, pageSize);
        var query = new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Product>();
        if (status != null && !status.isBlank()) {
            if (!Set.of("PENDING", "APPROVED", "REJECTED", "OFF_SHELF").contains(status)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "商品状态不合法");
            }
            query.eq("status", status);
        }
        long total = productMapper.selectCount(query);
        query.orderByDesc("created_at", "id").last("LIMIT " + pageSize + " OFFSET " + ((long) (page - 1) * pageSize));
        return new ProductDto.ProductPage(page, pageSize, total,
                productMapper.selectList(query).stream().map(product -> toResponse(product, admin)).toList());
    }

    @Override
    @Transactional
    public ProductDto.ProductResponse audit(Users login, Long id, com.fasterxml.jackson.databind.JsonNode input) {
        Users admin = requireAdmin(login);
        if (id == null || id <= 0 || input == null || !input.isObject() || !input.path("approved").isBoolean()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提交有效商品 ID 和布尔类型 approved");
        }
        input.fieldNames().forEachRemaining(key -> {
            if (!Set.of("approved", "reason").contains(key)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不允许提交字段：" + key);
        });
        boolean approved = input.get("approved").booleanValue();
        if (input.has("reason") && (!input.get("reason").isTextual() || input.get("reason").asText().isBlank()
                || input.get("reason").asText().length() > 255)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "审核原因必须为 1 至 255 字符");
        }
        if (!approved && !input.has("reason")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "拒绝必须填写原因");
        // 锁定商品后判断状态；相同决定重试返回原结果，冲突决定返回 409。
        Product product = productMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Product>()
                .eq("id", id).last("FOR UPDATE"));
        if (product == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商品不存在");
        String status = approved ? "APPROVED" : "REJECTED";
        String reason = approved ? null : input.get("reason").asText();
        if (status.equals(product.getStatus()) && java.util.Objects.equals(reason, product.getAuditReason())) return toResponse(product, admin);
        if (!"PENDING".equals(product.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "商品已审核或已下架，不能提交冲突的审核决定");
        if (approved) {
            Users seller = usersMapper.lockById(product.getSellerId());
            if (seller == null || seller.getDeletedAt() != null || !"APPROVED".equals(seller.getAuditStatus())
                    || !Set.of("USER", "MERCHANT").contains(seller.getRole())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "卖家已删除或未审核通过，不能通过商品审核");
            }
        }
        var update = new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<Product>();
        var now = java.time.LocalDateTime.now();
        update.eq("id", id).set("status", status).set("audit_reason", reason)
                .set("audited_by", admin.getId()).set("audited_at", now);
        productMapper.update(null, update);
        product.setStatus(status);
        product.setAuditReason(reason);
        product.setAuditedBy(admin.getId());
        product.setAuditedAt(now);
        return toResponse(product, admin);
    }

    private final ProductMapper productMapper;
    private final ProductImageMapper productImageMapper;
    private final UsersMapper usersMapper;
    private final ReviewMapper reviewMapper;

    public ProductServiceImpl(
            ProductMapper productMapper,
            ProductImageMapper productImageMapper,
            UsersMapper usersMapper,
            ReviewMapper reviewMapper) {
        this.productMapper = productMapper;
        this.productImageMapper = productImageMapper;
        this.usersMapper = usersMapper;
        this.reviewMapper = reviewMapper;
    }

    /**
     * 创建商品。
     *
     * 商品创建后统一为 PENDING，
     * 必须经过管理员审核才能公开展示。
     */
    @Override
    @Transactional
    public ProductDto.ProductResponse create(
            Users loginUser,
            ProductDto.ProductInput input) {

        checkSeller(loginUser);
        validateInput(input);

        Product product = new Product();

        product.setSellerId(loginUser.getId());
        product.setName(input.name());
        product.setCategory(input.category());
        product.setOriginalPrice(new BigDecimal(input.originalPrice()));
        product.setSalePrice(new BigDecimal(input.salePrice()));
        product.setSizeDescription(input.sizeDescription());
        product.setUsageInstructions(input.usageInstructions());
        product.setNegotiable(input.negotiable());
        product.setConditionLevel(input.conditionLevel());
        product.setStock(input.stock());

        /*
         * 新发布商品必须处于待审核状态。
         */
        product.setStatus("PENDING");

        if (productMapper.insert(product) != 1) {
            throw new IllegalStateException("商品保存失败");
        }

        saveImages(product.getId(), input.imageIds());

        Product saved = productMapper.selectById(product.getId());

        return toResponse(saved, loginUser);
    }

    /**
     * 公开浏览商品。
     *
     * 只有 APPROVED 商品可以被匿名用户看到。
     */
    @Override
    public ProductDto.ProductPage search(
            String keyword,
            String category,
            Long sellerId,
            String sortBy,
            String sortOrder,
            int page,
            int pageSize) {

        validatePage(page, pageSize);

        Page<Product> pageRequest =
                new Page<>(page, pageSize);

        LambdaQueryWrapper<Product> wrapper =
                new LambdaQueryWrapper<>();

        /*
         * 公开列表只查询审核通过的商品。
         * 售罄商品仍然可以展示，所以不能加 stock > 0。
         */
        wrapper.eq(Product::getStatus, "APPROVED");

        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(Product::getName, keyword.trim());
        }

        if (category != null && !category.isBlank()) {
            wrapper.eq(Product::getCategory, category.trim());
        }

        if (sellerId != null) {
            wrapper.eq(Product::getSellerId, sellerId);
        }

        /*
         * 只允许白名单字段排序，避免把前端参数直接拼接进 SQL。
         */
        applySort(wrapper, sortBy, sortOrder);

        Page<Product> result =
                productMapper.selectPage(pageRequest, wrapper);

        List<ProductDto.ProductResponse> items =
                result.getRecords()
                        .stream()
                        .map(product -> toResponse(product, null))
                        .toList();

        return new ProductDto.ProductPage(
                page,
                pageSize,
                result.getTotal(),
                items
        );
    }

    /**
     * 查询商品详情。
     *
     * APPROVED 商品公开可读。
     * 其他状态只有卖家本人或管理员可读。
     */
    @Override
    public ProductDto.ProductResponse getDetail(
            Long productId,
            Users loginUser) {

        Product product = productMapper.selectById(productId);

        if (product == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "商品不存在"
            );
        }

        boolean publicVisible =
                "APPROVED".equals(product.getStatus());

        boolean owner =
                loginUser != null
                        && product.getSellerId().equals(loginUser.getId());

        boolean admin =
                loginUser != null
                        && "ADMIN".equals(loginUser.getRole());

        boolean historicalBuyer =
                loginUser != null
                        && reviewMapper.hasBought(
                        loginUser.getId(),
                        productId);

        if (!publicVisible && !owner && !admin && !historicalBuyer) {
            /*
             * 对不可见商品统一返回 404，
             * 避免泄露商品是否存在。
             */
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "商品不存在"
            );
        }

        return toResponse(product, loginUser);
    }

    /**
     * 修改 REJECTED 或 OFF_SHELF 商品。
     *
     * 修改后重新进入 PENDING 状态。
     */
    @Override
    @Transactional
    public ProductDto.ProductResponse replace(
            Long productId,
            Users loginUser,
            ProductDto.ProductInput input) {

        checkSeller(loginUser);
        validateInput(input);

        Product product = productMapper.selectById(productId);

        if (product == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "商品不存在"
            );
        }

        if (!product.getSellerId().equals(loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "只能修改自己的商品"
            );
        }

        if (!"REJECTED".equals(product.getStatus())
                && !"OFF_SHELF".equals(product.getStatus())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "只有被拒绝或已下架的商品可以修改"
            );
        }

        product.setName(input.name());
        product.setCategory(input.category());
        product.setOriginalPrice(
                new BigDecimal(input.originalPrice()));
        product.setSalePrice(
                new BigDecimal(input.salePrice()));
        product.setSizeDescription(input.sizeDescription());
        product.setUsageInstructions(input.usageInstructions());
        product.setNegotiable(input.negotiable());
        product.setConditionLevel(input.conditionLevel());
        product.setStock(input.stock());

        /*
         * 重新提交审核。
         */
        product.setStatus("PENDING");
        product.setAuditReason(null);
        product.setAuditedBy(null);
        product.setAuditedAt(null);

        if (productMapper.updateById(product) != 1) {
            throw new IllegalStateException("商品修改失败");
        }

        /*
         * 商品图片整体替换。
         */
        productImageMapper.deleteByProductId(productId);
        saveImages(productId, input.imageIds());

        return toResponse(productMapper.selectById(productId), loginUser);
    }

    /**
     * 下架商品。
     *
     * APPROVED -> OFF_SHELF
     * OFF_SHELF 重复下架仍然返回成功。
     */
    @Override
    @Transactional
    public void unlist(
            Long productId,
            Users loginUser) {

        checkSeller(loginUser);

        Product product = productMapper.selectById(productId);

        if (product == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "商品不存在"
            );
        }

        if (!product.getSellerId().equals(loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "只能下架自己的商品"
            );
        }

        if ("OFF_SHELF".equals(product.getStatus())) {
            /*
             * 文档要求重复下架仍然成功。
             */
            return;
        }

        if (!"APPROVED".equals(product.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "只有审核通过的商品可以下架"
            );
        }

        product.setStatus("OFF_SHELF");

        if (productMapper.updateById(product) != 1) {
            throw new IllegalStateException("商品下架失败");
        }
    }

    /**
     * 查询当前用户自己的商品。
     */
    @Override
    public ProductDto.ProductPage listMine(
            Users loginUser,
            String view,
            int page,
            int pageSize) {

        checkSeller(loginUser);
        validatePage(page, pageSize);

        /*
        处理view参数，判断view是否为空，是的话就默认为“ALL”，
        不是就把前端传过来的view转大写
         */
        String actualView =
                view == null || view.isBlank()
                        ? "ALL"
                        : view.toUpperCase();//转大写

        Set<String> allowedViews = Set.of(
                "ALL",
                "PUBLISHED",
                "SOLD",
                "OFF_SHELF",
                "PENDING",
                "REJECTED"
        );

        if (!allowedViews.contains(actualView)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "view 参数不正确"
            );
        }

        Page<Product> pageRequest =
                new Page<>(page, pageSize);

        LambdaQueryWrapper<Product> wrapper =
                new LambdaQueryWrapper<>();

        wrapper.eq(Product::getSellerId, loginUser.getId());

        switch (actualView) {
            case "PUBLISHED" ->
                    wrapper.eq(Product::getStatus, "APPROVED");

            case "OFF_SHELF" ->
                    wrapper.eq(Product::getStatus, "OFF_SHELF");

            case "PENDING" ->
                    wrapper.eq(Product::getStatus, "PENDING");

            case "REJECTED" ->
                    wrapper.eq(Product::getStatus, "REJECTED");

            case "SOLD" ->
                /*
                 * SOLD 需要订单模块统计已确认收货且未退款的商品。
                 * 下单但未收货不计入已售出；完成退款后从该统计中排除。
                 */
                    wrapper.inSql(Product::getId, "SELECT product_id FROM orders WHERE received_at IS NOT NULL AND status <> 'REFUNDED'");

            case "ALL" -> {
                // 不额外添加状态条件
            }
        }

        wrapper.orderByDesc(Product::getCreatedAt)
                .orderByAsc(Product::getId);

        Page<Product> result =
                productMapper.selectPage(pageRequest, wrapper);

        List<ProductDto.ProductResponse> items =
                result.getRecords()
                        .stream()
                        .map(product -> toResponse(product, loginUser))
                        .toList();

        return new ProductDto.ProductPage(
                page,
                pageSize,
                result.getTotal(),
                items
        );
    }

    /**
     * 检查登录用户是否具有卖家身份。
     */
    private void checkSeller(Users user) {
        if (user == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        // 普通用户与商家都可以作为卖家；此检查由发布、修改、下架和个人商品列表共用。
        boolean validRole = "USER".equals(user.getRole()) || "MERCHANT".equals(user.getRole());

        if (!validRole) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "当前角色不能发布商品"
            );
        }

        if (!"APPROVED".equals(user.getAuditStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "账号尚未审核通过"
            );
        }
    }

    /**
     * 校验商品输入。
     */
    private void validateInput(ProductDto.ProductInput input) {
        BigDecimal originalPrice;
        BigDecimal salePrice;

        try {
            originalPrice =
                    new BigDecimal(input.originalPrice());

            salePrice =
                    new BigDecimal(input.salePrice());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "价格格式不正确"
            );
        }

        /*
         * 接口文档要求金额格式为两位小数。
         */
        if (!input.originalPrice()
                .matches("(0|[1-9][0-9]{0,9})\\.[0-9]{2}")
                || !input.salePrice()
                .matches("(0|[1-9][0-9]{0,9})\\.[0-9]{2}")) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "价格必须是保留两位小数的字符串"
            );
        }

        if (originalPrice.signum() <= 0
                || salePrice.signum() <= 0) {

            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "价格必须大于 0"
            );
        }

        if (salePrice.compareTo(originalPrice) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "售价不能高于原价"
            );
        }

        if (input.imageIds() == null
                || input.imageIds().isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "至少需要一张商品图片"
            );
        }

        /*
         * 图片 ID 不能重复。
         */
        if (input.imageIds().size()
                != new HashSet<>(input.imageIds()).size()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "商品图片不能重复"
            );
        }

        /*
         * imageIds 必须来自 /files 上传接口返回的真实 fileId。
         * openapi.yaml 中的 UUID 只是示例值，不能直接拿来创建商品。
         */
        for (String fileId : input.imageIds()) {
            if (fileId == null
                    || !fileId.matches(
                    "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-"
                            + "[1-5][0-9a-fA-F]{3}-"
                            + "[89abAB][0-9a-fA-F]{3}-"
                            + "[0-9a-fA-F]{12}$")) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "商品图片 ID 必须是有效的 UUID"
                );
            }

            if (productImageMapper.countProductFile(fileId) == 0) {
                throw new ResponseStatusException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "商品图片不存在或用途不是 PRODUCT: " + fileId
                );
            }
        }
    }

    /**
     * 保存商品图片。
     */
    private void saveImages(
            Long productId,
            List<String> imageIds) {

        for (int i = 0; i < imageIds.size(); i++) {
            ProductImage image = new ProductImage();
            image.setProductId(productId);
            image.setFileId(imageIds.get(i));
            image.setSortOrder(i);

            if (productImageMapper.insertOne(image) != 1) {
                throw new IllegalStateException("商品图片保存失败");
            }
        }
    }

    /**
     * 根据排序参数构造安全排序条件。
     */
    private void applySort(
            LambdaQueryWrapper<Product> wrapper,
            String sortBy,
            String sortOrder) {

        String actualSort =
                sortBy == null || sortBy.isBlank()
                        ? "createdAt"
                        : sortBy;

        boolean ascending =
                "asc".equalsIgnoreCase(sortOrder);

        switch (actualSort) {
            case "price" -> {
                if (ascending) {
                    wrapper.orderByAsc(Product::getSalePrice);
                } else {
                    wrapper.orderByDesc(Product::getSalePrice);
                }
            }

            case "createdAt" -> {
                if (ascending) {
                    wrapper.orderByAsc(Product::getCreatedAt);
                } else {
                    wrapper.orderByDesc(Product::getCreatedAt);
                }
            }

            /*
             * sales 和 positiveRate 需要订单、评价模块。
             * 目前先按创建时间排序，避免伪造统计数据。
             */
            case "sales", "positiveRate" ->
                    wrapper.orderByDesc(Product::getCreatedAt);

            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "sortBy 参数不正确"
            );
        }

        /*
         * 保证分页结果稳定。
         */
        wrapper.orderByAsc(Product::getId);
    }

    private void validatePage(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "page 必须大于等于 1，pageSize 必须在 1 到 100 之间"
            );
        }
    }

    /**
     * 将数据库实体转换成接口响应。
     */
    private ProductDto.ProductResponse toResponse(
            Product product,
            Users loginUser) {

        Users seller = usersMapper.selectById(product.getSellerId());

        String sellerDisplayName =
                seller == null
                        ? "未知卖家"
                        : seller.getName();

        List<String> imageIds =
                productImageMapper.findByProductId(product.getId())
                        .stream()
                        .map(ProductImage::getFileId)
                        .toList();

        /*
         * auditReason 只对卖家本人和管理员返回。
         */
        String auditReason = null;

        if (loginUser != null
                && (product.getSellerId().equals(loginUser.getId())
                || "ADMIN".equals(loginUser.getRole()))) {
            auditReason = product.getAuditReason();
        }

        /*
         * 销量统计已收货且未退款的订单数量；好评率由评价统计计算。
         * 没有评价时返回 null，表示尚无评价数据。
         */
        long sales = productMapper.soldQuantity(product.getId());
        long reviewTotal = reviewMapper.countReviews(true, product.getId());
        long positiveTotal = reviewMapper.countPositive(true, product.getId());

        Double positiveRate = reviewTotal == 0
                ? null
                : (double) positiveTotal / reviewTotal;

        return new ProductDto.ProductResponse(
                product.getId().toString(),
                product.getSellerId().toString(),
                sellerDisplayName,
                product.getName(),
                product.getCategory(),
                product.getOriginalPrice()
                        .setScale(2)
                        .toPlainString(),
                product.getSalePrice()
                        .setScale(2)
                        .toPlainString(),
                product.getSizeDescription(),
                product.getUsageInstructions(),
                product.getNegotiable(),
                product.getConditionLevel(),
                product.getStock(),
                product.getStatus(),
                auditReason,
                imageIds,
                sales,
                positiveRate,
                product.getCreatedAt()
                        .atZone(ZoneId.of("Asia/Shanghai"))
                        .toOffsetDateTime()
        );
    }
}
