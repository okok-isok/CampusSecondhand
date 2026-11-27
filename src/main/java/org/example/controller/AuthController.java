package org.example.controller;

import jakarta.servlet.http.HttpSession;
import org.example.entity.Users;
import org.example.service.UsersService;
import org.example.service.CaptchaService;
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
    private final CaptchaService captchaService;

    public record LoginInput(String phone, String password, String captchaId, String captchaCode) {}

    //获取图片验证码
    @GetMapping("/captchas")
    public ResponseEntity<?> captcha(HttpServletRequest request) {
        //`Cache‑Control:no‑store`告诉浏览器**不要缓存验证码图片**
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(captchaService.create(request.getSession()));
    }

    // 页面刷新或其他标签页重新登录后，前端可获取当前 Cookie 对应的 CSRF 令牌。
    @GetMapping("/session")//获取 CSRF 令牌
    public ResponseEntity<?> session(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute("loginUser") == null) {
            return ResponseEntity.status(401).body(Map.of("code", "UNAUTHENTICATED", "message", "请先登录"));
        }
        Object token = session.getAttribute("csrfToken");
        if (token == null) {
            token = UUID.randomUUID().toString();
            session.setAttribute("csrfToken", token);
        }
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(Map.of("csrfToken", token));
    }
    // SpringBoot3构造器注入,Spring 自动把已经创建好的 UsersServiceImpl 对象传进来赋值
    public AuthController(UsersService usersService, CaptchaService captchaService) {
        this.usersService = usersService;
        this.captchaService = captchaService;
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

        if ("MERCHANT".equals(users.getRole()) && (users.getShopName() == null || users.getShopName().isBlank()
                || users.getLicenseFileId() == null || users.getIdentityFileId() == null)) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_INPUT", "message", "商家必须填写店铺名并上传营业执照和身份证"));
        }
        if ("USER".equals(users.getRole()) && (users.getShopName() != null || users.getLicenseFileId() != null || users.getIdentityFileId() != null)) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_INPUT", "message", "普通用户不能提交商家证件"));
        }

        try {
            Long id = usersService.register(users);
            return ResponseEntity.status(201).body(
                    Map.of("userId", id.toString(), "auditStatus", "PENDING"));
        } catch (DuplicateKeyException e) {
            return ResponseEntity.status(409).body(
                    Map.of("code", "REGISTRATION_CONFLICT", "message", "注册信息已存在"));
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(Map.of("code", "INVALID_INPUT", "message", e.getReason()));
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_INPUT", "message", "注册资料不完整或证件不存在，请检查后重试"));
        }
    }

    /**
     * POST /api/session 登录
     */
    @PostMapping("/session")
    public ResponseEntity<?> login(@RequestBody LoginInput form, HttpServletRequest request) {
        return login(form, request, false);
    }

    @PostMapping("/admin/session")
    public ResponseEntity<?> adminLogin(@RequestBody LoginInput form, HttpServletRequest request) {
        return login(form, request, true);
    }

    // 普通登录与管理员登录共用流程；adminOnly 额外限制 ADMIN 角色，并非由前端决定权限。
    private ResponseEntity<?> login(LoginInput form, HttpServletRequest request, boolean adminOnly) {
        if (form.phone() == null || !form.phone().matches("[0-9]{11}") || form.password() == null || form.password().isBlank()) {
            return ResponseEntity.badRequest().body(
                    Map.of("code", "INVALID_INPUT", "message", "请填写 phone 和 password"));
        }

        // 校验图片验证码
        if (!captchaService.verify(request.getSession(false), form.captchaId(), form.captchaCode())) {
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_CAPTCHA", "message", "验证码错误或已过期，请刷新后重试"));
        }

        Users user;
        try {
            user = usersService.login(form.phone(), form.password());
        } catch (IllegalStateException e) {
            return ResponseEntity.status(403).body(
                    Map.of("code", "AUDIT_DENIED", "message", e.getMessage()));
        }

        if (user == null) {
            return ResponseEntity.status(401).body(
                    Map.of("code", "INVALID_CREDENTIALS", "message", "手机号或密码错误"));
        }

        if (adminOnly && !"ADMIN".equals(user.getRole())) {
            return ResponseEntity.status(403).body(Map.of("code", "FORBIDDEN", "message", "此入口仅允许管理员登录"));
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
        // 登录成功后轮换会话 ID，防止沿用登录前的会话标识；同时生成新的 CSRF 令牌。
        // Servlet 安全 API：登录成功生成新 sessionId，**防止会话固定漏洞**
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

        session.invalidate();//销毁整个session，清除全部session数据，实现登出
        return ResponseEntity.noContent().build();
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> invalidJson() {
        return ResponseEntity.badRequest().body(
                Map.of("code", "INVALID_INPUT", "message", "请求体必须是有效的 JSON"));
    }
}
