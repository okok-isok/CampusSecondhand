package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpSession;
import org.example.dto.CheckoutDto;
import org.example.entity.Users;
import org.example.service.CheckoutService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
public class CheckoutController {

    private static final Logger log =
            LoggerFactory.getLogger(CheckoutController.class);

    private final CheckoutService checkoutService;

    public CheckoutController(CheckoutService checkoutService) {
        this.checkoutService = checkoutService;
    }

    @PostMapping("/checkouts")
    public ResponseEntity<CheckoutDto.Result> checkout(
            @SessionAttribute("loginUser") Users loginUser,
            HttpSession session,
            @RequestHeader(
                    value = "X-CSRF-Token",
                    required = false) String token,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false) String key,
            @RequestBody JsonNode body) {

        Object expected = session.getAttribute("csrfToken");

        if (token == null || expected == null || !token.equals(expected)) {
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    "缺少或无效的 X-CSRF-Token");
        }

        CheckoutDto.Input input = CheckoutDto.parse(body);

        CheckoutDto.Outcome outcome = checkoutService.checkout(
                loginUser.getId(), key, input);

        return ResponseEntity.status(outcome.created() ? 201 : 200)
                .body(outcome.result());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> businessError(ResponseStatusException ex) {
        int status = ex.getStatusCode().value();

        String code = switch (status) {
            case 400 -> "INVALID_INPUT";
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> "CONFLICT";
            case 422 -> "BUSINESS_RULE";
            default -> "CHECKOUT_ERROR";
        };

        // 接口文档明确要求价格变化时返回 PRICE_CHANGED。
        if (status == 409 && "PRICE_CHANGED".equals(ex.getReason())) {
            code = "PRICE_CHANGED";
        }

        String message = "PRICE_CHANGED".equals(code)
                ? "商品价格已变化，请刷新并重新确认"
                : ex.getReason();

        return ResponseEntity.status(status)
                .body(Map.of("code", code, "message", message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> invalidJson() {
        return ResponseEntity.badRequest().body(
                Map.of("code", "INVALID_INPUT",
                        "message", "请求体必须是有效的 JSON"));
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<?> concurrentConflict(
            PessimisticLockingFailureException ex) {

        log.warn("结算锁竞争，事务已回滚", ex);

        return ResponseEntity.status(409).body(
                Map.of("code", "RETRY_REQUIRED",
                        "message", "结算并发冲突，请保持原幂等键重试"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> dataConflict(DataIntegrityViolationException ex) {
        log.error("结算数据约束冲突", ex);

        return ResponseEntity.status(409).body(
                Map.of("code", "CONFLICT",
                        "message", "结算数据冲突，请刷新后重试"));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<?> unexpected(RuntimeException ex) {
        log.error("结算失败", ex);

        return ResponseEntity.internalServerError().body(
                Map.of("code", "INTERNAL_ERROR",
                        "message", "服务器内部错误"));
    }
}