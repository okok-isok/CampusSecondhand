package org.example.controller;

import jakarta.servlet.http.HttpSession;
import org.example.service.RegistrationFileService;
import org.example.service.UsersService;
import org.example.entity.Users;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
public class RegistrationFileController {
    // 路由允许匿名进入，但文件是否公开由 Service 按用途、归属和商品审核状态判断。
    @GetMapping("/files/{id}")
    public ResponseEntity<byte[]> read(@PathVariable String id, jakarta.servlet.http.HttpServletRequest request) {
        var session = request.getSession(false);
        Long viewerId = session != null && session.getAttribute("loginUser") instanceof Users user ? user.getId() : null;
        var image = files.read(id, viewerId);
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.parseMediaType(image.contentType()))
                .header("X-Content-Type-Options", "nosniff")
                .header("Cache-Control", "private, no-store")
                .body(image.bytes());
    }
    private final RegistrationFileService files;
    private final UsersService users;
    public RegistrationFileController(RegistrationFileService files, UsersService users) {
        this.files = files;
        this.users = users;
    }

    @PostMapping(value = "/files", consumes = "multipart/form-data")
    public ResponseEntity<?> upload(@RequestParam String purpose, @RequestParam MultipartFile file, HttpSession session,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        // 注册证件支持登录前上传；商品图片必须由审核通过的登录用户上传，并验证 CSRF。
        if ("PRODUCT".equals(purpose)) {
            if (!(session.getAttribute("loginUser") instanceof Users login)) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "商品图片上传需要先登录");
            }
            Users current = users.getById(login.getId());
            if (current == null || current.getDeletedAt() != null) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "登录账号已失效");
            }
            if (!java.util.Set.of("USER", "MERCHANT").contains(current.getRole())
                    || !"APPROVED".equals(current.getAuditStatus())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅审核通过的普通用户或商家可上传商品图片");
            }
            if (token == null || token.isBlank() || !token.equals(session.getAttribute("csrfToken"))) {
                return ResponseEntity.status(403).body(Map.of("code", "INVALID_CSRF_TOKEN", "message", "CSRF 令牌缺失或无效"));
            }
            return ResponseEntity.status(201).body(Map.of("fileId", files.uploadProduct(file, current.getId())));
        }
        // 匿名证件上传按当前 Session 计数；这只是会话级限制，不是按 IP 的全局限流。
        synchronized (session) {
            Long start = (Long) session.getAttribute("uploadWindowStart");
            Integer count = (Integer) session.getAttribute("uploadWindowCount");
            long now = System.currentTimeMillis();
            if (start == null || now - start > 60_000) {
                session.setAttribute("uploadWindowStart", now);
                count = 0;
            }
            if (count != null && count >= 10) {
                return ResponseEntity.status(429).body(Map.of("code", "RATE_LIMITED", "message", "上传过于频繁，请稍后重试"));
            }
            session.setAttribute("uploadWindowCount", count == null ? 1 : count + 1);
        }
        return ResponseEntity.status(201).body(Map.of("fileId", files.upload(purpose, file)));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("code", "INVALID_FILE", "message", ex.getReason()));
    }
}
