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
    //验证码字符集，去掉容易混淆 0/O、1/I
    private static final String LETTERS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private final SecureRandom random = new SecureRandom();//密码学安全随机数
    // 答案只保存在服务端 Session；返回前端的 Challenge 仅包含编号、图片和有效期。
    private record Answer(String id, String code, long expiresAt) implements java.io.Serializable {}
    //验证码编号 id、正确答案 code、到期时间戳 expiresAt

    @Override
    // 每次创建随机四位字符并绘制 PNG；刷新会覆盖该会话的旧验证码。
    public Challenge create(HttpSession session) {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 4; i++) code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
        BufferedImage image = new BufferedImage(140, 48, BufferedImage.TYPE_INT_RGB);
        //绘图画笔；绘制背景、干扰线条、4 位验证码字符，每个字符 y 坐标随机偏移，防 OCR 识别
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(242, 247, 250));
            g.fillRect(0, 0, 140, 48);//填充矩形
            //循环画 12 条**干扰线**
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
            //**内存输出流**，把图片数据写到内存里的字节数组
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(image, "png", bytes);
            String id = UUID.randomUUID().toString();
            //给 session 加锁。多个请求同时访问同一个用户 session（并发），
            // 防止多线程同时读写 session 造成数据错乱、脏数据。
            synchronized (session) {
                session.setAttribute(KEY, new Answer(id, code.toString(), System.currentTimeMillis() + 120_000));
            }
            //`data:image/png;base64,` 是固定前缀，浏览器 img 标签识别这个格式，直接渲染图片，不用额外请求图片地址
            //`Base64.getEncoder()`：JDK Base64 编码器，把二进制字节转成文本字符串
            //`bytes.toByteArray()`：把刚才内存流里面 png 二进制拿出来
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
