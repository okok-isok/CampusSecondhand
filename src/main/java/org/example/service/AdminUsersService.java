package org.example.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.example.entity.Users;
import java.util.Map;

public interface AdminUsersService {
    Users edit(Long id, JsonNode input);
    Users level(Long id, int level);
    void delete(Long id);
    Map<String, Object> list(String role, String auditStatus, String keyword, int page, int pageSize);
    Users get(Long id);
    Users audit(Long id, Long adminId, JsonNode input);
}
