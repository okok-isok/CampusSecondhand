package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpSession;
import org.example.dto.CartDto;
import org.example.entity.Users;
import org.example.service.CartService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/cart/items")
public class CartController {

    private static final Logger log =
            LoggerFactory.getLogger(CartController.class);
    //log.error：把完整异常堆栈（SQL、报错详情）打印在后端服务器日志里，**给程序员排查**

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public CartDto.CartResponse getCart(
            @SessionAttribute("loginUser") Users loginUser) {

        return cartService.getCart(loginUser.getId());
    }

    @PostMapping
    public ResponseEntity<CartDto.Item> add(
            @SessionAttribute("loginUser") Users loginUser,
            HttpSession session,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token,
            @RequestBody JsonNode body) {

        checkCsrf(session, token);
        requireFields(body, "productId", "quantity");

        JsonNode productIdNode = body.get("productId");
        if (!productIdNode.isTextual()) {
            throw invalid("productId 必须是字符串");
        }

        //字符串转数字
        Long productId = parseId(productIdNode.textValue());
        int quantity = parseQuantity(body.get("quantity"));

        CartDto.AddOutcome outcome =
                cartService.add(loginUser.getId(), productId, quantity);

        return ResponseEntity
                .status(outcome.created() ? 201 : 200)
                .body(outcome.item());
    }

    @PatchMapping("/{id}")
    public CartDto.Item updateQuantity(
            @PathVariable String id,
            @SessionAttribute("loginUser") Users loginUser,
            HttpSession session,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token,
            @RequestBody JsonNode body) {

        checkCsrf(session, token);//CSRF 令牌校验
        requireFields(body, "quantity");//校验 JSON 字段

        return cartService.updateQuantity(
                loginUser.getId(),
                parseId(id),
                parseQuantity(body.get("quantity"))
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @PathVariable String id,
            @SessionAttribute("loginUser") Users loginUser,
            HttpSession session,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {

        checkCsrf(session, token);
        cartService.delete(loginUser.getId(), parseId(id));

        // 204 不应返回 JSON 或 Result 对象。
        return ResponseEntity.noContent().build();
    }

    private void checkCsrf(HttpSession session, String actualToken) {
        Object expectedToken = session.getAttribute("csrfToken");

        if (actualToken == null || expectedToken == null
                || !actualToken.equals(expectedToken)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "缺少或无效的 X-CSRF-Token");
        }
    }

    /**
     * 校验必填字段，并拒绝接口文档未定义的额外字段。
     */
    private void requireFields(JsonNode body, String... fields) {
        if (body == null || !body.isObject() || body.size() != fields.length) {
            throw invalid("请求字段缺失或包含额外字段");
        }

        for (String field : fields) {
            if (!body.hasNonNull(field)) {
                throw invalid("缺少字段：" + field);
            }
        }
    }

    /*
    参数解析校验
     */
    private Long parseId(String text) {
        if (text == null || !text.matches("[1-9][0-9]*")) {
            throw invalid("ID 必须是正整数字符串");
        }

        try {
            return Long.valueOf(text);
        } catch (NumberFormatException ex) {
            throw invalid("ID 超出数据库支持的范围");
        }
    }

    /*
    参数解析校验
     */
    private int parseQuantity(JsonNode node) {
        if (node == null || !node.isIntegralNumber()
                || !node.canConvertToInt() || node.intValue() < 1) {
            throw invalid("quantity 必须是大于等于 1 的整数");
        }

        return node.intValue();
    }

    private ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(ResponseStatusException.class)
    //**捕获指定类型的异常**
    //监听：只要这个 Controller 里面抛出 `ResponseStatusException`，就进入这个方法
    public ResponseEntity<?> handleBusinessError(ResponseStatusException ex) {
        String code = switch (ex.getStatusCode().value()) {
            case 400 -> "INVALID_INPUT";
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> "CONFLICT";
            case 422 -> "BUSINESS_RULE";
            default -> "CART_ERROR";
        };

        return ResponseEntity.status(ex.getStatusCode()).body(
                Map.of("code", code, "message", ex.getReason()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    //前端传的 JSON 格式写错了，比如少大括号、逗号写错，
    // Spring 无法解析 JSON → 抛出这个异常，进入这个方法，返回固定提示。
    public ResponseEntity<?> handleInvalidJson() {
        return ResponseEntity.badRequest().body(
                Map.of("code", "INVALID_INPUT", "message", "请求体必须是有效的 JSON"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    //**数据库约束冲突**
    public ResponseEntity<?> handleDataConflict(DataIntegrityViolationException ex) {
        log.error("购物车数据约束冲突", ex);

        return ResponseEntity.status(409).body(
                Map.of("code", "CONFLICT", "message", "购物车数据发生冲突，请刷新后重试"));
    }

    @ExceptionHandler(RuntimeException.class)
    //这是**兜底捕获**！
    //所有上面没有单独捕获的、其他运行时异常，都会走到这里。
    public ResponseEntity<?> handleUnexpectedError(RuntimeException ex) {
        // 详细错误写入后端日志，客户端不返回 SQL 或堆栈。
        log.error("购物车接口处理失败", ex);

        return ResponseEntity.internalServerError().body(
                Map.of("code", "INTERNAL_ERROR", "message", "服务器内部错误"));
    }
}
//### 执行优先级（非常重要）
//
//Spring 匹配异常的时候：**精准的异常优先，父类靠后**
//顺序：
//
//1. 先匹配 HttpMessageNotReadableException（精准）
//2. 再匹配 DataIntegrityViolationException（精准）
//3. 再匹配 ResponseStatusException（精准）
//4. 最后才是 RuntimeException（所有运行时异常的父类，兜底）