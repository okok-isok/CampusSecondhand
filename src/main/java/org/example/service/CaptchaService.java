package org.example.service;

import jakarta.servlet.http.HttpSession;

/** 验证码生成与一次性校验；数据绑定当前 Session，答案不返回客户端。 */
public interface CaptchaService {
    record Challenge(String captchaId, String imageBase64, int expiresIn) {}
    Challenge create(HttpSession session);
    boolean verify(HttpSession session, String captchaId, String captchaCode);
}
