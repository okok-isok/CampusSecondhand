package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.example.entity.Users;
import org.example.service.ProfileService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class ProfileController {
    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping("/me")
    public Map<String, Object> getMe(HttpServletRequest request) {
        Users loginUser = currentUser(request);//本类私有工具方法，从 session 取出登录用户
        return profile(profileService.getProfile(loginUser.getId()));
        //静态工具，把 Users 实体转成对外输出的 Map（脱敏、时间转换）
    }

    @PatchMapping("/me")
    public ResponseEntity<?> updateMe(HttpServletRequest request, @RequestBody JsonNode body) {
        Users loginUser = currentUser(request);
        HttpSession session = request.getSession(false);
        String token = request.getHeader("X-CSRF-Token");//读取请求头 CSRF 令牌
        if (token == null || token.isBlank() || !token.equals(session.getAttribute("csrfToken"))) {
            return ResponseEntity.status(403).body(
                    Map.of("code", "INVALID_CSRF_TOKEN", "message", "CSRF 令牌缺失或无效"));
        }
        Users updated = profileService.updateProfile(loginUser.getId(), body);
        updated.setPasswordHash(null);
        session.setAttribute("loginUser", updated);
        return ResponseEntity.ok(profile(updated));
    }

    private Users currentUser(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        //instanceof Users user Java17 模式匹配：
        // 如果 session 存的对象是 Users 类型，直接赋值给 user 变量。
        if (session == null || !(session.getAttribute("loginUser") instanceof Users user)
                || user.getId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "未登录，请先登录");
        }
        return user;
    }

    // 响应字段显式列出，避免直接序列化 Users 时泄露密码哈希等内部字段。
    public static Map<String, Object> profile(Users user) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", user.getId().toString());
        result.put("role", user.getRole());
        result.put("name", user.getName());
        result.put("phone", user.getPhone());
        result.put("email", user.getEmail());
        result.put("city", user.getCity());
        result.put("gender", user.getGender());
        result.put("bankAccount", user.getBankAccount());
        result.put("shopName", user.getShopName());
        result.put("merchantLevel", user.getMerchantLevel());
        result.put("licenseFileId", user.getLicenseFileId());
        result.put("identityFileId", user.getIdentityFileId());
        result.put("auditStatus", user.getAuditStatus());
        result.put("auditReason", user.getAuditReason());
        result.put("createdAt", user.getCreatedAt() == null ? null
                : user.getCreatedAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime());
        return result;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> handleProfileError(ResponseStatusException ex) {
        String code = switch (ex.getStatusCode().value()) {
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "FORBIDDEN";
            default -> "INVALID_INPUT";
        };
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("code", code, "message", ex.getReason()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> invalidJson() {
        return ResponseEntity.badRequest().body(
                Map.of("code", "INVALID_INPUT", "message", "请求体必须是有效的 JSON 对象"));
    }
}
