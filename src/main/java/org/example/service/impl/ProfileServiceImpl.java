package org.example.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import org.example.entity.Users;
import org.example.mapper.UsersMapper;
import org.example.service.ProfileService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;

@Service
public class ProfileServiceImpl implements ProfileService {
    // JSON 字段名到数据库列名的白名单：角色、审核状态等不允许通过个人资料接口修改。
    private static final Map<String, String> COLUMNS = Map.of(
            "email", "email", "city", "city", "gender", "gender",
            "bankAccount", "bank_account", "shopName", "shop_name");
    private final UsersMapper usersMapper;
    private final Validator validator;//Jakarta 校验框架，用来校验邮箱格式

    public ProfileServiceImpl(UsersMapper usersMapper, Validator validator) {
        this.usersMapper = usersMapper;
        this.validator = validator;
    }

    @Override
    public Users getProfile(Long userId) {
        return requireActiveUser(usersMapper.selectById(userId));
    }

    @Override
    @Transactional
    public Users updateProfile(Long userId, JsonNode patch) {
        if (patch == null || !patch.isObject() || patch.isEmpty()) {
            throw invalid("至少提交一个可修改的资料字段");
        }
        // 锁定当前用户，避免更新过程中账号状态或角色发生变化。
        Users user = requireActiveUser(usersMapper.lockById(userId));
        UpdateWrapper<Users> update = new UpdateWrapper<>();
        update.eq("id", userId).isNull("deleted_at");
        patch.fields().forEachRemaining(entry -> {
            String field = entry.getKey();
            JsonNode node = entry.getValue();
            if (!COLUMNS.containsKey(field)) {
                throw invalid("不允许修改字段：" + field);
            }
            if (!node.isTextual()) {
                throw invalid(field + " 必须是非 null 字符串");
            }
            String value = node.textValue();
            switch (field) {
                case "email" -> {
                    if (value.isBlank() || value.length() > 254
                            || !validator.validateValue(EmailInput.class, "email", value).isEmpty()) {
                        throw invalid("邮箱格式不正确或超过 254 字符");
                    }
                }
                case "city", "shopName" -> {
                    if (value.isBlank() || value.codePointCount(0, value.length()) > 100) {
                        throw invalid(field + " 长度须为 1 至 100 字符");
                    }
                    if ("shopName".equals(field) && !"MERCHANT".equals(user.getRole())) {
                        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅商家可以修改店铺名");
                    }
                }
                case "gender" -> {
                    if (!Set.of("MALE", "FEMALE", "UNDISCLOSED").contains(value)) {
                        throw invalid("性别必须为 MALE、FEMALE 或 UNDISCLOSED");
                    }
                }
                case "bankAccount" -> {
                    if (!value.matches("[0-9]{16}")) {
                        throw invalid("银行卡号须为 16 位数字");
                    }
                }
                default -> throw invalid("不允许修改字段：" + field);
            }
            // 只更新白名单中的已提交字段，未提交字段保持原值。
            update.set(COLUMNS.get(field), value);
        });
        usersMapper.update(null, update);
        //第一个参数传 null：代表不要传入实体对象，完全使用 UpdateWrapper 组装 where 和 set；
        return getProfile(userId);
    }

    private Users requireActiveUser(Users user) {
        if (user == null || user.getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号不存在或已删除，请重新登录");
        }
        if (!"APPROVED".equals(user.getAuditStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "账号尚未审核通过");
        }
        return user;
    }

    private ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public static class EmailInput {
        @Email
        private String email;
    }
}
