package org.example.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.example.entity.Users;
import org.example.mapper.UsersMapper;
import org.example.service.AdminUsersService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

@Service
public class AdminUsersServiceImpl implements AdminUsersService {
    private final UsersMapper users;
    public AdminUsersServiceImpl(UsersMapper users) { this.users = users; }
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Override
    @Transactional
    // 只接受资料白名单字段；持有用户行锁后校验和更新，未提交字段保持原值。
    public Users edit(Long id, JsonNode input) {
        Users target = users.lockById(id);
        if (target == null || target.getDeletedAt() != null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在");
        if (input == null || !input.isObject() || input.isEmpty()) throw invalid("请提交修改字段");
        var columns = Map.of("name", "name", "phone", "phone", "email", "email", "city", "city", "gender", "gender", "bankAccount", "bank_account", "shopName", "shop_name");
        UpdateWrapper<Users> update = new UpdateWrapper<>();
        update.eq("id", id);
        input.fields().forEachRemaining(entry -> {
            String key = entry.getKey();
            if (!columns.containsKey(key) || !entry.getValue().isTextual()) throw invalid("不允许的字段或类型：" + key);
            String val = entry.getValue().asText();
            boolean valid = switch (key) {
                case "name" -> !val.isBlank() && val.length() <= 50;
                case "city", "shopName" -> !val.isBlank() && val.length() <= 100;
                case "phone" -> val.matches("[0-9]{11}");
                case "bankAccount" -> val.matches("[0-9]{16}");
                case "gender" -> Set.of("MALE", "FEMALE", "UNDISCLOSED").contains(val);
                case "email" -> val.length() <= 254 && val.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
                default -> false;
            };
            if (!valid || (key.equals("shopName") && !"MERCHANT".equals(target.getRole()))) throw invalid("字段不合法：" + key);
            update.set(columns.get(key), val);
        });
        users.update(null, update);
        return get(id);
    }

    @Override
    @Transactional
    public Users level(Long id, int level) {
        Users target = users.lockById(id);
        if (target == null || target.getDeletedAt() != null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在");
        if (level < 1 || level > 5) throw invalid("等级必须为1至5");
        if (!"MERCHANT".equals(target.getRole()) || !"APPROVED".equals(target.getAuditStatus())) throw invalid("仅已审核商家可设置等级");
        users.update(null, new UpdateWrapper<Users>().eq("id", id).set("merchant_level", level));
        return get(id);
    }

    @Override
    @Transactional
    // 逻辑删除保留历史订单关联；同时下架在售商品。已有会话在后续受保护请求中失效。
    public void delete(Long id) {
        Users target = users.lockById(id);
        if (target == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在");
        if ("ADMIN".equals(target.getRole())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "不能删除管理员");
        if (target.getDeletedAt() != null) return;
        users.update(null, new UpdateWrapper<Users>().eq("id", id).set("deleted_at", LocalDateTime.now()));
        jdbc.update("UPDATE products SET status='OFF_SHELF' WHERE seller_id=? AND status='APPROVED'", id);
    }

    @Override
    public Map<String, Object> list(String role, String auditStatus, String keyword, int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) throw invalid("分页参数不合法");
        QueryWrapper<Users> query = new QueryWrapper<>();
        query.isNull("deleted_at");
        if (role != null && !role.isBlank()) {
            if (!Set.of("USER", "MERCHANT", "ADMIN").contains(role)) throw invalid("角色不合法");
            query.eq("role", role);
        }
        if (auditStatus != null && !auditStatus.isBlank()) {
            if (!Set.of("PENDING", "APPROVED", "REJECTED").contains(auditStatus)) throw invalid("审核状态不合法");
            query.eq("audit_status", auditStatus);
        }
        if (keyword != null && !keyword.isBlank()) query.and(q -> q.like("name", keyword).or().like("phone", keyword));
        long total = users.selectCount(query);
        query.orderByDesc("created_at", "id").last("LIMIT " + pageSize + " OFFSET " + ((long) (page - 1) * pageSize));
        return Map.of("items", users.selectList(query), "total", total, "page", page, "pageSize", pageSize);
    }

    @Override
    public Users get(Long id) {
        Users user = users.selectById(id);
        if (user == null || user.getDeletedAt() != null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在");
        return user;
    }

    @Override
    @Transactional
    // 审核写入决定、操作人和时间；商家通过时必须指定等级，拒绝时必须说明原因。
    public Users audit(Long id, Long adminId, JsonNode input) {
        if (input == null || !input.isObject() || !input.path("approved").isBoolean()) throw invalid("approved 必须是布尔值");
        input.fieldNames().forEachRemaining(key -> {
            if (!Set.of("approved", "reason", "merchantLevel").contains(key)) throw invalid("不允许提交字段：" + key);
        });
        Users user = users.lockById(id);
        if (user == null || user.getDeletedAt() != null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在");
        if ("APPROVED".equals(user.getAuditStatus()) || "ADMIN".equals(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该用户不能重复审核");
        }
        boolean approved = input.path("approved").booleanValue();
        if (input.has("reason") && (!input.get("reason").isTextual() || input.get("reason").asText().isBlank()
                || input.get("reason").asText().length() > 255)) throw invalid("审核原因必须为 1 至 255 字符");
        if (!approved && !input.has("reason")) throw invalid("拒绝时必须填写原因");
        if (!"MERCHANT".equals(user.getRole()) && input.has("merchantLevel")) throw invalid("普通用户不能设置商家等级");
        if ((approved && "MERCHANT".equals(user.getRole())) || input.has("merchantLevel")) {
            JsonNode level = input.path("merchantLevel");
            if (!level.isIntegralNumber() || !level.canConvertToInt() || level.intValue() < 1 || level.intValue() > 5) throw invalid("商家等级必须为 1 至 5");
        }
        UpdateWrapper<Users> update = new UpdateWrapper<>();
        update.eq("id", id).set("audit_status", approved ? "APPROVED" : "REJECTED")
                .set("audit_reason", approved ? null : input.get("reason").asText())
                .set("audited_by", adminId).set("audited_at", LocalDateTime.now());
        if (approved && "MERCHANT".equals(user.getRole())) update.set("merchant_level", input.get("merchantLevel").intValue());
        users.update(null, update);
        return get(id);
    }

    private ResponseStatusException invalid(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
