package org.example.controller;

import org.example.dto.WalletResponse;
import org.example.entity.Users;
import org.example.service.WalletService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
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
}