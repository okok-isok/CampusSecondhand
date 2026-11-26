package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpSession;
import org.example.dto.ReturnDto;
import org.example.entity.Users;
import org.example.service.ReturnService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
public class ReturnController {

    private static final Logger log =
            LoggerFactory.getLogger(ReturnController.class);

    private final ReturnService returnService;

    public ReturnController(ReturnService returnService) {
        this.returnService = returnService;
    }

    //申请退货
    @PostMapping("/orders/{id}/return")
    public ResponseEntity<ReturnDto.Item> requestReturn(
            @PathVariable String id,
            @SessionAttribute("loginUser") Users loginUser,
            HttpSession session,
            @RequestHeader(
                    value = "X-CSRF-Token",
                    required = false) String token,
            @RequestBody JsonNode body) {

        checkCsrf(session, token);//校验 csrf 令牌是否合法

        if (body == null || !body.isObject()
                || body.size() != 1
                || !body.path("reason").isTextual()) {
            throw bad("请求体只能包含字符串 reason");
        }

        ReturnDto.Item result = returnService.requestReturn(
                loginUser.getId(),
                parseId(id),
                body.get("reason").textValue());

        return ResponseEntity.status(201).body(result);
    }

    //查询退货
    @GetMapping("/returns")
    public ReturnDto.Page listReturns(
            @SessionAttribute("loginUser") Users loginUser,
            @RequestParam String side,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {

        return returnService.listReturns(
                loginUser.getId(), side, status, page, pageSize);
    }

    //卖家审核
    @PutMapping("/returns/{id}/decision")
    public ReturnDto.Item decideReturn(
            @PathVariable String id,
            @SessionAttribute("loginUser") Users loginUser,
            HttpSession session,
            @RequestHeader(
                    value = "X-CSRF-Token",
                    required = false) String token,
            @RequestBody JsonNode body) {

        checkCsrf(session, token);

        if (body == null || !body.isObject()
                || !body.path("approved").isBoolean()) {
            throw bad("approved 必须是布尔值");
        }

        int expectedSize = body.has("reason") ? 2 : 1;
        if (body.size() != expectedSize) {
            throw bad("请求中包含未定义字段");
        }

        String reason = null;
        if (body.has("reason")) {
            if (!body.get("reason").isTextual()) {
                throw bad("reason 必须是字符串");
            }
            reason = body.get("reason").textValue();
        }

        return returnService.decideReturn(
                loginUser.getId(),
                parseId(id),
                body.get("approved").booleanValue(),
                reason);
    }

    //确认收到退货
    @PutMapping("/returns/{id}/receipt")
    public ReturnDto.Item receiveReturn(
            @PathVariable String id,
            @SessionAttribute("loginUser") Users loginUser,
            HttpSession session,
            @RequestHeader(
                    value = "X-CSRF-Token",
                    required = false) String token) {

        checkCsrf(session, token);

        return returnService.receiveReturn(
                loginUser.getId(), parseId(id));
    }

    private void checkCsrf(HttpSession session, String token) {
        Object expected = session.getAttribute("csrfToken");

        if (token == null || expected == null || !token.equals(expected)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "缺少或无效的 X-CSRF-Token");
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
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST, message);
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
            default -> "RETURN_ERROR";
        };

        return ResponseEntity.status(status).body(
                Map.of("code", code, "message", ex.getReason()));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class
    })
    public ResponseEntity<?> invalidInput() {
        return ResponseEntity.badRequest().body(
                Map.of("code", "INVALID_INPUT",
                        "message", "请求字段缺失或格式错误"));
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<?> lockConflict(
            PessimisticLockingFailureException ex) {

        log.warn("退货事务发生锁竞争，事务已回滚", ex);

        return ResponseEntity.status(409).body(
                Map.of("code", "RETRY_REQUIRED",
                        "message", "操作发生并发冲突，请重试"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> dataConflict(
            DataIntegrityViolationException ex) {

        log.error("退货数据约束冲突", ex);

        return ResponseEntity.status(409).body(
                Map.of("code", "CONFLICT",
                        "message", "退货记录或资金数据冲突，请刷新后重试"));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<?> unexpected(RuntimeException ex) {
        log.error("退货接口处理失败", ex);

        return ResponseEntity.internalServerError().body(
                Map.of("code", "INTERNAL_ERROR",
                        "message", "服务器内部错误"));
    }
}