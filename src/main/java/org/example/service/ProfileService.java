package org.example.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.example.entity.Users;

public interface ProfileService {

    Users getProfile(Long userId);

    Users updateProfile(Long userId, JsonNode patch);
}
