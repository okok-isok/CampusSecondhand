package org.example.controller;

import org.example.dto.WalletResponse;
import org.example.entity.Users;
import org.example.service.impl.WalletServiceImpl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpSession;
import org.example.service.impl.RechargeServiceImpl;

import java.util.Map;

@RestController//项目启动阶段，Spring 扫描所有 `@RestController` 类，以此找到匹配的那个 Controller
public class WalletController {

    private final WalletServiceImpl walletService;
    private final RechargeServiceImpl rechargeService;

    public WalletController(WalletServiceImpl walletService,
                            RechargeServiceImpl rechargeService) {
        this.walletService = walletService;
        this.rechargeService = rechargeService;
    }

    @GetMapping("/me/wallet")
    public WalletResponse.Summary getWallet(
            @SessionAttribute("loginUser") Users loginUser) {
        return walletService.getWallet(loginUser.getId());
    }

    @GetMapping("/me/wallet/entries")
    public WalletResponse.EntryPage getEntries(
            @SessionAttribute("loginUser") Users loginUser,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {

        return walletService.getEntries(loginUser.getId(), page, pageSize);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> handleWalletError(ResponseStatusException ex) {
        String code = switch (ex.getStatusCode().value()) {
            case 400 -> "INVALID_INPUT";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> "CONFLICT";
            case 422 -> "BUSINESS_RULE";
            default -> "WALLET_ERROR";
        };

        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("code", code, "message", ex.getReason()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<?> handleInvalidParameter() {
        return ResponseEntity.badRequest()
                .body(Map.of("code", "INVALID_INPUT", "message", "参数格式错误"));
    }

    /// 管理员充值
    @PostMapping("/admin/users/{id}/recharges")
    public ResponseEntity<?> recharge(
            @PathVariable long id,
            @SessionAttribute("loginUser") Users loginUser,
            HttpSession session,
            @RequestHeader(value = "X-CSRF-Token", required = false) String csrfToken,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JsonNode body) {

        if (!"ADMIN".equals(loginUser.getRole())) {
            return ResponseEntity.status(403)
                    .body(Map.of("code", "FORBIDDEN", "message", "仅管理员可充值"));
        }

        if (csrfToken == null || !csrfToken.equals(session.getAttribute("csrfToken"))) {
            return ResponseEntity.status(403)
                    .body(Map.of("code", "INVALID_CSRF_TOKEN", "message", "CSRF 令牌无效"));
        }

        if (id <= 0 || body == null || !body.isObject() || body.size() != 1
                || !body.path("amount").isTextual()) {
            return ResponseEntity.badRequest().body(
                    Map.of("code", "INVALID_INPUT", "message", "请提交有效用户 ID 和字符串金额"));
        }

        RechargeServiceImpl.Outcome outcome = rechargeService.recharge(
                loginUser.getId(), id, key, body.get("amount").textValue());

        return ResponseEntity.status(outcome.created() ? 201 : 200)
                .body(outcome.entry());
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<?> handleInvalidJson() {
        return ResponseEntity.badRequest()
                .body(Map.of("code", "INVALID_INPUT", "message", "请求体必须是有效的 JSON"));
    }
}