package org.example.service;

import org.springframework.web.multipart.MultipartFile;

/** 统一处理注册证件和商品图片；注册文件先上传，用户创建后再绑定归属。 */
public interface RegistrationFileService {
    record ImageContent(byte[] bytes, String contentType) {}
    ImageContent read(String id, Long viewerId);
    String upload(String purpose, MultipartFile file);
    String uploadProduct(MultipartFile file, Long ownerId);
    void bind(String id, String purpose, Long userId);
}
