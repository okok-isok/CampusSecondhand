package org.example.controller;

import jakarta.servlet.http.HttpSession;
import org.example.entity.Users;
import org.example.service.UsersService;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;


@RestController//项目启动阶段，Spring 扫描所有 `@RestController` 类，以此找到匹配的那个 Controller
public class AuthController {
    private final UsersService usersService;
    // SpringBoot3构造器注入,Spring 自动把已经创建好的 UsersServiceImpl 对象传进来赋值
    public AuthController(UsersService usersService) {
        this.usersService = usersService;
    }

    /**
     * POST /registrations 用户注册
     */
    @PostMapping("/registrations")
    public ResponseEntity<?> register(@RequestBody Users users) {
        if (users.getPhone() == null || users.getPhone().isBlank()
                || users.getPasswordHash() == null || users.getPasswordHash().isBlank()) {
            return ResponseEntity.badRequest().body(
                    Map.of("code", "INVALID_INPUT", "message", "手机号和密码不能为空"));
        }
        if (!"USER".equals(users.getRole()) && !"MERCHANT".equals(users.getRole())) {
            return ResponseEntity.badRequest().body(
                    Map.of("code", "INVALID_ROLE", "message", "注册角色必须为 USER 或 MERCHANT"));
        }

        try {
            Long id = usersService.register(users);
            return ResponseEntity.status(201).body(
                    Map.of("userId", id.toString(), "auditStatus", "PENDING"));
        } catch (DuplicateKeyException e) {
            return ResponseEntity.status(409).body(
                    Map.of("code", "REGISTRATION_CONFLICT", "message", "注册信息已存在"));
        }
    }

    /**
     * POST /api/session 登录
     */
    @PostMapping("/session")
    public ResponseEntity<?> login(@RequestBody Users form, HttpServletRequest request) {
        if (form.getPhone() == null || form.getPasswordHash() == null) {
            return ResponseEntity.badRequest().body(
                    Map.of("code", "INVALID_INPUT", "message", "请填写 phone 和 password"));
        }

        Users user;
        try {
            user = usersService.login(form.getPhone(), form.getPasswordHash());
        } catch (IllegalStateException e) {
            return ResponseEntity.status(403).body(
                    Map.of("code", "AUDIT_DENIED", "message", e.getMessage()));
        }

        if (user == null) {
            return ResponseEntity.status(401).body(
                    Map.of("code", "INVALID_CREDENTIALS", "message", "手机号或密码错误"));
        }

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("id", user.getId().toString());
        profile.put("role", user.getRole());
        profile.put("name", user.getName());
        profile.put("phone", user.getPhone());
        profile.put("email", user.getEmail());
        profile.put("city", user.getCity());
        profile.put("gender", user.getGender());
        profile.put("bankAccount", user.getBankAccount());
        profile.put("shopName", user.getShopName());
        profile.put("merchantLevel", user.getMerchantLevel());
        profile.put("licenseFileId", user.getLicenseFileId());
        profile.put("identityFileId", user.getIdentityFileId());
        profile.put("auditStatus", user.getAuditStatus());
        profile.put("auditReason", user.getAuditReason());
        profile.put("createdAt", user.getCreatedAt()
                .atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime());

        HttpSession session = request.getSession();
        request.changeSessionId();
        String token = UUID.randomUUID().toString();
        user.setPasswordHash(null);
        session.setAttribute("loginUser", user);
        session.setAttribute("csrfToken", token);

        return ResponseEntity.ok().header("X-CSRF-Token", token)
                .body(Map.of("user", profile, "csrfToken", token));
    }


    /**
     * DELETE /api/session 登出
     */
    @DeleteMapping("/session")
    public ResponseEntity<?> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute("loginUser") == null) {
            return ResponseEntity.status(401).body(
                    Map.of("code", "UNAUTHENTICATED", "message", "请先登录"));
        }

        String token = request.getHeader("X-CSRF-Token");
        if (token == null || !token.equals(session.getAttribute("csrfToken"))) {
            return ResponseEntity.status(403).body(
                    Map.of("code", "INVALID_CSRF_TOKEN", "message", "登录令牌缺失或无效"));
        }

        session.invalidate();
        return ResponseEntity.noContent().build();
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> invalidJson() {
        return ResponseEntity.badRequest().body(
                Map.of("code", "INVALID_INPUT", "message", "请求体必须是有效的 JSON"));
    }
}
