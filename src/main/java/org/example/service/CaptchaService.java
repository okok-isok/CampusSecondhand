package org.example.service;

import jakarta.servlet.http.HttpSession;

public interface CaptchaService {
    record Challenge(String captchaId, String imageBase64, int expiresIn) {}
    Challenge create(HttpSession session);
    boolean verify(HttpSession session, String captchaId, String captchaCode);
}
