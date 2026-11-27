package org.example.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.example.entity.Users;

/** 当前登录用户的资料读取与局部更新；实现类负责账号状态和字段白名单校验。 */
public interface ProfileService {

    Users getProfile(Long userId);

    Users updateProfile(Long userId, JsonNode patch);
}
