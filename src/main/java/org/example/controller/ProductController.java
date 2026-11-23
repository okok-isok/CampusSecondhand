package org.example.controller;

import jakarta.validation.Valid;
import org.example.dto.ProductDto;
import org.example.entity.Users;
import org.example.service.ProductService;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController//项目启动阶段，Spring 扫描所有 `@RestController` 类，以此找到匹配的那个 Controller 方法
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    /**
     * POST /api/products
     *
     * 登录用户发布商品。
     * 创建后状态为 PENDING。
     */
    @PostMapping("/products")
    public ResponseEntity<?> create(
            @SessionAttribute("loginUser") Users loginUser,
            //`@SessionAttribute("loginUser")`：从 Session 里面取出登录时存的用户对象，
            // **取不到直接 401，不需要自己判断 null**
            @Valid @RequestBody ProductDto.ProductInput input
            //`@RequestBody`：把前端 POST 的 JSON 请求体，自动转成 ProductInput record
    ) {

        ProductDto.ProductResponse response =
                productService.create(loginUser, input);

        return ResponseEntity
                .status(201)
                .body(response);
    }

    /**
     * GET /api/products
     *
     * 公开浏览商品。
     */
    @GetMapping("/products")
    public ProductDto.ProductPage search(
            @RequestParam(required = false) String keyword,//`required=false`代表可以不传
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Long sellerId,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortOrder,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {

        return productService.search(
                keyword,
                category,
                sellerId,
                sortBy,
                sortOrder,
                page,
                pageSize
        );
    }

    /**
     * GET /api/products/{id}
     *
     * 已审核商品公开可读。
     */
    @GetMapping("/products/{id}")
    public ProductDto.ProductResponse getDetail(
            @PathVariable Long id,//`@PathVariable`：路径变量
            @SessionAttribute(//`required=false`：没登录也可以访问这个接口
                    value = "loginUser",
                    required = false
            ) Users loginUser) {

        return productService.getDetail(id, loginUser);
    }

    /**
     * PUT /api/products/{id}
     *
     * 只能修改自己的 REJECTED 或 OFF_SHELF 商品。
     */
    @PutMapping("/products/{id}")
    public ProductDto.ProductResponse replace(
            @PathVariable Long id,
            @SessionAttribute("loginUser") Users loginUser,
            @Valid @RequestBody ProductDto.ProductInput input) {

        return productService.replace(id, loginUser, input);
    }

    /**
     * DELETE /api/products/{id}/listing
     *
     * 下架自己的已审核商品。
     */
    @DeleteMapping("/products/{id}/listing")
    public ResponseEntity<Void> unlist(
            @PathVariable Long id,
            @SessionAttribute("loginUser") Users loginUser) {

        productService.unlist(id, loginUser);

        return ResponseEntity.noContent().build();
    }

    /**
     * GET /api/me/products
     *
     * 查看当前用户发布的商品。
     */
    @GetMapping("/me/products")
    public ProductDto.ProductPage listMine(
            @SessionAttribute("loginUser") Users loginUser,
            @RequestParam(defaultValue = "ALL") String view,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {

        return productService.listMine(
                loginUser,
                view,
                page,
                pageSize
        );
    }

    /**
     * 商品接口自己的错误格式。
     */
    @ExceptionHandler(ResponseStatusException.class)//控制器内异常处理器
    public ResponseEntity<?> handleBusinessError(
            ResponseStatusException ex) {

        int status = ex.getStatusCode().value();

        String code = switch (status) {
            case 400 -> "INVALID_INPUT";
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> "CONFLICT";
            case 422 -> "BUSINESS_RULE";
            default -> "PRODUCT_ERROR";
        };

        return ResponseEntity
                .status(status)
                .body(Map.of(
                        "code", code,
                        "message", ex.getReason()
                ));
    }

    /**
     * 兜底处理数据库约束错误，避免向 Apifox 返回 Spring 默认的 trace。
     * 正常情况下图片会在 Service 层提前校验，这里用于并发或其他外键错误。
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> handleDataIntegrityError() {
        return ResponseEntity
                .unprocessableEntity()
                .body(Map.of(
                        "code", "BUSINESS_RULE",
                        "message", "商品图片不存在、已被占用或数据不符合约束"
                ));
    }
}
