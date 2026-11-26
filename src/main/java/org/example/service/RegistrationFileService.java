package org.example.service;

import org.springframework.web.multipart.MultipartFile;

public interface RegistrationFileService {
    record ImageContent(byte[] bytes, String contentType) {}
    ImageContent read(String id, Long viewerId);
    String upload(String purpose, MultipartFile file);
    String uploadProduct(MultipartFile file, Long ownerId);
    void bind(String id, String purpose, Long userId);
}
