package org.example.service;

import java.util.Map;

public interface OrderService {
    Map<String, Object> meeting(Long userId, Long id, com.fasterxml.jackson.databind.JsonNode input);
    Map<String, Object> confirmMeeting(Long userId, Long id);
    Map<String, Object> receipt(Long userId, Long id);
    Map<String, Object> list(Long userId, String side, String status, int page, int pageSize);
    Map<String, Object> get(Long userId, Long id);
}
