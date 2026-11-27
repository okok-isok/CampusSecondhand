package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.example.dto.ProductDto;
import org.example.entity.Users;
import org.example.service.ProductService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/admin/products")
public class AdminProductController {
    private final ProductService products;
    public AdminProductController(ProductService products) { this.products = products; }

    private Users currentUser(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null || !(session.getAttribute("loginUser") instanceof Users user)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        return user;
    }

    @GetMapping
    public ProductDto.ProductPage list(HttpServletRequest request, @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int pageSize) {
        return products.adminList(currentUser(request), status, page, pageSize);
    }

    // 控制器负责 CSRF；Service 再从数据库确认管理员身份并锁定商品执行审核。
    @PutMapping("/{id}/audit")
    public ResponseEntity<?> audit(HttpServletRequest request, @PathVariable Long id, @RequestBody JsonNode input) {
        Users user = currentUser(request);
        String token = request.getHeader("X-CSRF-Token");
        if (token == null || token.isBlank() || !token.equals(request.getSession(false).getAttribute("csrfToken"))) {
            return ResponseEntity.status(403).body(Map.of("code", "INVALID_CSRF_TOKEN", "message", "CSRF 令牌缺失或无效"));
        }
        return ResponseEntity.ok(products.audit(user, id, input));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> error(ResponseStatusException ex) {
        String code = switch (ex.getStatusCode().value()) {
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> "CONFLICT";
            default -> "INVALID_INPUT";
        };
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("code", code, "message", ex.getReason()));
    }

    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ResponseEntity<?> invalidInput() {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_INPUT", "message", "参数或 JSON 格式不正确"));
    }
}
