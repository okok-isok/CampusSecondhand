package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpSession;
import org.example.entity.Users;
import org.example.service.AdminUsersService;
import org.example.service.UsersService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/admin/users")
public class AdminUsersController {
    private final AdminUsersService admins;
    private final UsersService users;
    public AdminUsersController(AdminUsersService admins, UsersService users) { this.admins = admins; this.users = users; }

    // 从数据库重新确认管理员身份和账号状态，不能仅信任旧 Session 或前端菜单。
    private Users requireAdmin(HttpSession session) {
        if (!(session.getAttribute("loginUser") instanceof Users login)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        Users current = users.getById(login.getId());
        if (current == null || current.getDeletedAt() != null || !"ADMIN".equals(current.getRole())
                || !"APPROVED".equals(current.getAuditStatus())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可操作");
        return current;
    }

    private void write(HttpSession session, String token) {
        requireAdmin(session);
        if (token == null || !token.equals(session.getAttribute("csrfToken"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "CSRF 令牌无效");
    }
    @PatchMapping("/{id}")
    public Map<String, Object> edit(HttpSession session, @PathVariable Long id, @RequestBody JsonNode input,
            @RequestHeader(value="X-CSRF-Token", required=false) String token) {
        write(session, token); return ProfileController.profile(admins.edit(id, input));
    }
    @PutMapping("/{id}/merchant-level")
    public Map<String, Object> level(HttpSession session, @PathVariable Long id, @RequestBody JsonNode input,
            @RequestHeader(value="X-CSRF-Token", required=false) String token) {
        write(session, token);
        if (!input.isObject() || input.size()!=1 || !input.path("level").isIntegralNumber() || !input.path("level").canConvertToInt()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "等级参数不合法");
        return ProfileController.profile(admins.level(id,input.get("level").intValue()));
    }
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(HttpSession session, @PathVariable Long id,
            @RequestHeader(value="X-CSRF-Token", required=false) String token) {
        write(session,token); admins.delete(id); return ResponseEntity.noContent().build();
    }

    @GetMapping
    public Map<String, Object> list(HttpSession session, @RequestParam(required = false) String role,
            @RequestParam(required = false) String auditStatus, @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int pageSize) {
        requireAdmin(session);
        Map<String, Object> result = new java.util.LinkedHashMap<>(admins.list(role, auditStatus, keyword, page, pageSize));
        var items = (java.util.List<?>) result.get("items");
        result.put("items", items.stream().map(item -> ProfileController.profile((Users) item)).toList());
        return result;
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(HttpSession session, @PathVariable Long id) { requireAdmin(session); return ProfileController.profile(admins.get(id)); }

    @PutMapping("/{id}/audit")
    public Map<String, Object> audit(HttpSession session, @PathVariable Long id, @RequestBody JsonNode input,
            @RequestHeader(value = "X-CSRF-Token", required = false) String token) {
        Users admin = requireAdmin(session);
        if (token == null || !token.equals(session.getAttribute("csrfToken"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "CSRF 令牌无效");
        return ProfileController.profile(admins.audit(id, admin.getId(), input));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> error(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("code", "ADMIN_USER_ERROR", "message", ex.getReason()));
    }
}
