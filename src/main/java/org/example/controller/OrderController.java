package org.example.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.example.entity.Users;
import org.example.service.OrderService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/orders")
public class OrderController {
    private final OrderService orders;
    public OrderController(OrderService orders) { this.orders = orders; }
    // 写操作先确认登录，再匹配会话中的 CSRF 令牌；读操作只需要确认登录。
    private Long writer(HttpServletRequest request) {
        Long id = userId(request);
        String token = request.getHeader("X-CSRF-Token");
        if (token == null || !token.equals(request.getSession(false).getAttribute("csrfToken"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "CSRF 令牌无效");
        return id;
    }
    @PutMapping("/{id}/meeting")
    public Map<String, Object> meeting(HttpServletRequest request, @PathVariable Long id, @RequestBody com.fasterxml.jackson.databind.JsonNode input) { return orders.meeting(writer(request), id, input); }
    @PutMapping("/{id}/meeting-confirmation")
    public Map<String, Object> confirmMeeting(HttpServletRequest request, @PathVariable Long id) { return orders.confirmMeeting(writer(request), id); }
    @PutMapping("/{id}/receipt")
    public Map<String, Object> receipt(HttpServletRequest request, @PathVariable Long id) { return orders.receipt(writer(request), id); }
    private Long userId(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null || !(session.getAttribute("loginUser") instanceof Users user)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        return user.getId();
    }
    @GetMapping
    public Map<String, Object> list(HttpServletRequest request, @RequestParam String side,
            @RequestParam(required = false) String status, @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return orders.list(userId(request), side, status, page, pageSize);
    }
    @GetMapping("/{id}")
    public Map<String, Object> get(HttpServletRequest request, @PathVariable Long id) { return orders.get(userId(request), id); }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("code", "ORDER_ERROR", "message", ex.getReason()));
    }
}
