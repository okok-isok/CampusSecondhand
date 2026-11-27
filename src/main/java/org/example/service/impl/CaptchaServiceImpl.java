package org.example.service.impl;

import jakarta.servlet.http.HttpSession;
import org.example.service.CaptchaService;
import org.springframework.stereotype.Service;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.imageio.ImageIO;

@Service
public class CaptchaServiceImpl implements CaptchaService {
    private static final String KEY = "imageCaptcha";
    private static final String LETTERS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private final SecureRandom random = new SecureRandom();
    // 答案只保存在服务端 Session；返回前端的 Challenge 仅包含编号、图片和有效期。
    private record Answer(String id, String code, long expiresAt) implements java.io.Serializable {}

    @Override
    // 每次创建随机四位字符并绘制 PNG；刷新会覆盖该会话的旧验证码。
    public Challenge create(HttpSession session) {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 4; i++) code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
        BufferedImage image = new BufferedImage(140, 48, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(242, 247, 250));
            g.fillRect(0, 0, 140, 48);
            for (int i = 0; i < 12; i++) {
                g.setColor(new Color(140 + random.nextInt(100), 140 + random.nextInt(100), 140 + random.nextInt(100)));
                g.drawLine(random.nextInt(140), random.nextInt(48), random.nextInt(140), random.nextInt(48));
            }
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 30));
            for (int i = 0; i < 4; i++) {
                g.setColor(new Color(random.nextInt(100), random.nextInt(100), random.nextInt(100)));
                g.drawString(code.substring(i, i + 1), 12 + i * 31, 32 + random.nextInt(8));
            }
        } finally { g.dispose(); }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(image, "png", bytes);
            String id = UUID.randomUUID().toString();
            synchronized (session) {
                session.setAttribute(KEY, new Answer(id, code.toString(), System.currentTimeMillis() + 120_000));
            }
            return new Challenge(id, "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray()), 120);
        } catch (java.io.IOException ex) { throw new IllegalStateException("验证码生成失败", ex); }
    }

    @Override
    // 同一会话内同步“读取并删除”：成功或失败都只允许尝试一次，且不能跨会话使用。
    public boolean verify(HttpSession session, String id, String code) {
        if (session == null) return false;
        synchronized (session) {
            Object stored = session.getAttribute(KEY);
            session.removeAttribute(KEY);
            return stored instanceof Answer answer && answer.id().equals(id)
                    && answer.expiresAt() > System.currentTimeMillis()
                    && code != null && answer.code().equalsIgnoreCase(code.trim());
        }
    }
}
