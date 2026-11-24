package org.example.service.impl;

import org.example.dto.CartDto;
import org.example.entity.CartItem;
import org.example.entity.Product;
import org.example.entity.Users;
import org.example.mapper.CartItemMapper;
import org.example.mapper.UsersMapper;
import org.example.service.CartService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class CartServiceImpl implements CartService {

    private final CartItemMapper cartItemMapper;
    private final UsersMapper usersMapper;

    public CartServiceImpl(
            CartItemMapper cartItemMapper,
            UsersMapper usersMapper) {
        this.cartItemMapper = cartItemMapper;
        this.usersMapper = usersMapper;
    }

    @Override
    @Transactional(readOnly = true)
    public CartDto.CartResponse getCart(Long userId) {
        // 查询数据库中的当前用户状态，避免只依赖旧 Session。
        checkBuyer(usersMapper.selectById(userId));

        List<CartDto.Item> items = cartItemMapper.findViews(userId)
                .stream()
                .map(row -> toItem(row, userId))
                .toList();

        return new CartDto.CartResponse(items);
    }

    @Override
    @Transactional
    public CartDto.AddOutcome add(
            Long userId,
            Long productId,
            int quantity) {

        checkQuantity(quantity);

        /*
         * 使用项目已有的 UsersMapper.lockById()。
         * 同一个用户同时加购时，先锁用户行，使本模块的写操作依次执行。
         * 这样能避免两次请求同时认为购物车项尚不存在。
         */
        checkBuyer(usersMapper.lockById(userId));

        Product product = cartItemMapper.lockProduct(productId);
        checkProduct(product, userId);

        CartItem item = cartItemMapper.findByUserAndProduct(userId, productId);
        boolean created = item == null;

        /*
         * 转成 long 再相加，避免 int 相加溢出。
         * 最终数量不能超过库存，因此保存时仍是合法 int。
         */
        long finalQuantity = created
                ? quantity
                : (long) item.getQuantity() + quantity;

        checkStock(product, finalQuantity);

        if (created) {
            item = new CartItem();
            item.setUserId(userId);
            item.setProductId(productId);
            item.setQuantity((int) finalQuantity);

            if (cartItemMapper.insert(item) != 1) {
                throw new IllegalStateException("新增购物车项失败");
            }
        } else {
            item.setQuantity((int) finalQuantity);

            if (cartItemMapper.updateById(item) != 1) {
                throw new IllegalStateException("更新购物车数量失败");
            }
        }

        return new CartDto.AddOutcome(
                created,
                toItem(cartItemMapper.findView(item.getId(), userId), userId)
        );
    }

    @Override
    @Transactional
    public CartDto.Item updateQuantity(
            Long userId,
            Long cartItemId,
            int quantity) {

        checkQuantity(quantity);
        checkBuyer(usersMapper.lockById(userId));

        // 不接受直接按 ID 修改，必须确认该记录属于当前用户。
        CartItem item = requireOwned(cartItemId, userId);

        Product product = cartItemMapper.lockProduct(item.getProductId());
        checkProduct(product, userId);
        checkStock(product, quantity);

        // PATCH 是替换最终数量，而不是在原数量上累加。
        item.setQuantity(quantity);

        if (cartItemMapper.updateById(item) != 1) {
            throw new IllegalStateException("修改购物车数量失败");
        }

        return toItem(cartItemMapper.findView(cartItemId, userId), userId);
    }

    @Override
    @Transactional
    public void delete(Long userId, Long cartItemId) {
        checkBuyer(usersMapper.lockById(userId));

        CartItem item = requireOwned(cartItemId, userId);

        /*
         * 删除不要求商品仍然可购买。
         * 下架或缺货商品也必须能够从购物车移除。
         */
        if (cartItemMapper.deleteById(item.getId()) != 1) {
            throw new IllegalStateException("删除购物车项失败");
        }
    }

    /*
    查购物车项并且校验归属，找不到 / 不属于自己抛 404
     */
    private CartItem requireOwned(Long cartItemId, Long userId) {
        CartItem item = cartItemMapper.findOwned(cartItemId, userId);

        if (item == null) {
            // 不区分“确实不存在”和“属于别人”，避免泄露其他人的记录。
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "购物车项不存在");
        }

        return item;
    }

    /*
    用户校验：账号没删除、角色 USER/MERCHANT、审核状态 APPROVED
     */
    private void checkBuyer(Users user) {
        if (user == null || user.getDeletedAt() != null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "账号不存在或已停用，请重新登录");
        }

        boolean allowedRole = "USER".equals(user.getRole())
                || "MERCHANT".equals(user.getRole());

        if (!allowedRole || !"APPROVED".equals(user.getAuditStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "仅审核通过的普通用户和商家可以使用购物车");
        }
    }

    private void checkQuantity(int quantity) {
        if (quantity < 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "quantity 必须是大于等于 1 的整数");
        }
    }

    /*
    商品存在、不能买自己的商品、商品审核通过、卖家状态正常
     */
    private void checkProduct(Product product, Long buyerId) {
        if (product == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "商品不存在");
        }

        if (product.getSellerId().equals(buyerId)) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY, "不能购买自己出售的商品");
        }

        if (!"APPROVED".equals(product.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "商品不存在或尚未公开");
        }

        Users seller = usersMapper.selectById(product.getSellerId());
        boolean allowedSeller = seller != null
                && seller.getDeletedAt() == null
                && "APPROVED".equals(seller.getAuditStatus())
                && ("USER".equals(seller.getRole())
                || "MERCHANT".equals(seller.getRole()));

        if (!allowedSeller) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "卖家当前不可交易");
        }
    }

    private void checkStock(Product product, long quantity) {
        if (quantity > product.getStock()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "库存不足，当前库存为 " + product.getStock());
        }
    }

    /**
     * 购物车查询不能简单过滤下架或缺货商品。
     * 应保留购物车项，明确告诉前端为什么不能购买。
     */
    private CartDto.Item toItem(CartDto.Row row, Long buyerId) {
        String reason = null;

        if (row.getSellerId().equals(buyerId)) {
            reason = "不能购买自己出售的商品";
        } else if (Boolean.TRUE.equals(row.getSellerDeleted())
                || !"APPROVED".equals(row.getSellerAuditStatus())) {
            reason = "卖家当前不可交易";
        } else if (!"APPROVED".equals(row.getProductStatus())) {
            reason = "商品已下架或尚未审核通过";
        } else if (row.getStock() < row.getQuantity()) {
            reason = "库存不足";
        }

        return new CartDto.Item(
                row.getId().toString(),
                row.getProductId().toString(),
                row.getSellerId().toString(),
                row.getSellerDisplayName(),
                row.getProductName(),
                row.getCoverImageId(),
                row.getUnitPrice().setScale(2).toPlainString(),
                row.getQuantity(),
                row.getStock(),
                reason == null,
                reason
        );
    }
}