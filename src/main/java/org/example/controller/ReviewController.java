package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpSession;
import org.example.dto.ReviewDto;
import org.example.entity.Users;
import org.example.service.ReviewService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

@RestController
public class ReviewController {

    private static final Logger log =
            LoggerFactory.getLogger(ReviewController.class);

    private static final Set<String> INPUT_FIELDS =
            Set.of("rating", "serviceRating", "content");
    // 允许前端传的JSON key，其他key一律拒绝，防止多余字段

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @PostMapping("/orders/{id}/reviews")
    public ResponseEntity<ReviewDto.Item> create(
            @PathVariable("id") String id,
            @SessionAttribute(value = "loginUser", required = false)
            Users loginUser,
            HttpSession session,
            @RequestHeader(value = "X-CSRF-Token", required = false)
            String token,
            @RequestBody JsonNode body) {

        Long userId = requireLogin(loginUser);
        checkCsrf(session, token);

        ReviewDto.Item result = reviewService.create(
                userId,
                parseId(id),
                parseInput(body)
        );

        // 真正的 HTTP 201，不是在 JSON 中放一个 code=201。
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @GetMapping("/products/{id}/reviews")
    public ReviewDto.Page listProductReviews(
            @PathVariable("id") String id,
            @SessionAttribute(value = "loginUser", required = false)
            Users loginUser,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "pageSize", defaultValue = "10") int pageSize) {

        return reviewService.listProductReviews(
                loginUser == null ? null : loginUser.getId(),
                parseId(id),
                page,
                pageSize
        );
    }

    @GetMapping("/users/{id}/reviews")
    public ReviewDto.BuyerPage listBuyerReviews(
            @PathVariable("id") String id,
            @SessionAttribute(value = "loginUser", required = false)
            Users loginUser,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "pageSize", defaultValue = "10") int pageSize) {

        return reviewService.listBuyerReviews(
                requireLogin(loginUser),
                parseId(id),
                page,
                pageSize
        );
    }

    /*
     * 用 JsonNode 严格校验原始 JSON。
     *
     * 防止 "5" 被自动转换为整数 5；
     * 防止客户端额外提交 direction、orderId 等字段；
     * 显式提交 serviceRating:null 也会被拒绝。
     */
    private ReviewDto.Input parseInput(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw bad("请求体必须是 JSON 对象");
        }

        Iterator<String> fields = body.fieldNames();
        while (fields.hasNext()) {
            if (!INPUT_FIELDS.contains(fields.next())) {
                throw bad("请求体包含未定义字段");
            }
        }

        Integer rating = readRating(body.get("rating"), "rating");

        Integer serviceRating = null;
        if (body.has("serviceRating")) {//判断评分在1-5范围内
            serviceRating = readRating(
                    body.get("serviceRating"),
                    "serviceRating");
        }

        JsonNode content = body.get("content");
        if (content == null || !content.isTextual()) {
            throw bad("content 必须是字符串");
        }

        return new ReviewDto.Input(
                rating,
                serviceRating,
                content.textValue()
        );
    }

    private Integer readRating(JsonNode value, String field) {
        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToInt()
                || value.intValue() < 1
                || value.intValue() > 5) {
            throw bad(field + " 必须是 1～5 的整数");
        }

        return value.intValue();
    }

    private Long requireLogin(Users user) {
        if (user == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "未登录，请先登录");
        }

        return user.getId();
    }

    private void checkCsrf(HttpSession session, String token) {
        Object expected = session.getAttribute("csrfToken");

        if (token == null || expected == null || !token.equals(expected)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "缺少或无效的 X-CSRF-Token");
        }
    }

    private Long parseId(String text) {
        if (text == null || !text.matches("[1-9][0-9]*")) {
            throw bad("ID 必须是正整数字符串");
        }

        try {
            return Long.valueOf(text);
        } catch (NumberFormatException ex) {
            throw bad("ID 超出数据库范围");
        }
    }

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    // 以下异常处理仅作用于当前 Controller，不改变其他模块。
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> businessError(ResponseStatusException ex) {
        int status = ex.getStatusCode().value();

        String code = switch (status) {
            case 400 -> "INVALID_INPUT";
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> "CONFLICT";
            default -> "REVIEW_ERROR";
        };

        return ResponseEntity.status(status).body(
                Map.of(
                        "code", code,
                        "message", ex.getReason() == null
                                ? "请求处理失败"
                                : ex.getReason()
                )
        );
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<?> invalidInput() {
        return ResponseEntity.badRequest().body(
                Map.of(
                        "code", "INVALID_INPUT",
                        "message", "请求体或参数格式错误"
                )
        );
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<?> duplicateReview() {
        return ResponseEntity.status(409).body(
                Map.of(
                        "code", "CONFLICT",
                        "message", "该订单当前方向已经评价，不能重复提交"
                )
        );
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<?> lockConflict(
            PessimisticLockingFailureException ex) {
        log.warn("提交评价发生锁冲突，事务已回滚", ex);

        return ResponseEntity.status(409).body(
                Map.of(
                        "code", "RETRY_REQUIRED",
                        "message", "操作发生并发冲突，请重试"
                )
        );
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<?> unexpected(RuntimeException ex) {
        // 详细异常留在服务端日志，不把 SQL 或堆栈暴露给客户端。
        log.error("评价接口处理失败", ex);

        return ResponseEntity.internalServerError().body(
                Map.of(
                        "code", "INTERNAL_ERROR",
                        "message", "服务器内部错误"
                )
        );
    }
}