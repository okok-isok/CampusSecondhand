package org.example.service.impl;

import org.example.service.RegistrationFileService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import javax.imageio.ImageIO;
import java.io.*;
import java.nio.file.*;
import java.util.Set;
import java.util.UUID;

@Service
public class RegistrationFileServiceImpl implements RegistrationFileService {
    @Override
    // 已审核商品图片公开；其他文件仅向有效所有者、管理员或符合条件的历史买家提供。
    public ImageContent read(String id, Long viewerId) {
        if (id == null || !id.matches("[0-9a-fA-F-]{36}")) throw notFound();
        var rows = jdbc.queryForList("SELECT owner_id,purpose,storage_key,content_type FROM uploaded_files WHERE id=?", id);
        if (rows.isEmpty()) throw notFound();
        var file = rows.get(0);
        Object owner = file.get("owner_id");
        boolean product = "PRODUCT".equals(file.get("purpose"));
        boolean allowed = product && jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_images pi JOIN products p ON p.id=pi.product_id WHERE pi.file_id=? AND p.status='APPROVED'",
                Long.class, id) > 0;
        if (!allowed && owner != null && viewerId != null) {
            var viewers = jdbc.queryForList("SELECT role FROM users WHERE id=? AND deleted_at IS NULL AND audit_status='APPROVED'", viewerId);
            if (!viewers.isEmpty()) {
                allowed = "ADMIN".equals(viewers.get(0).get("role")) || ((Number) owner).longValue() == viewerId.longValue();
                if (!allowed && product) {
                    allowed = jdbc.queryForObject("SELECT COUNT(*) FROM product_images pi JOIN orders o ON o.product_id=pi.product_id WHERE pi.file_id=? AND o.buyer_id=?",
                            Long.class, id, viewerId) > 0;
                }
            }
        }
        if (!allowed) throw notFound();
        String type = (String) file.get("content_type");
        if (!Set.of("image/png", "image/jpeg").contains(type)) throw notFound();
        try {
            // 同时检查规范化路径和真实路径，避免存储键或符号链接指向上传目录之外。
            Path path = directory.resolve((String) file.get("storage_key")).normalize();
            if (!path.startsWith(directory) || !Files.isRegularFile(path)
                    || !path.toRealPath().startsWith(directory.toRealPath())) throw notFound();
            return new ImageContent(Files.readAllBytes(path), type);
        } catch (IOException ex) { throw notFound(); }
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "图片不存在或无权访问");
    }
    private final JdbcTemplate jdbc;
    private final Path directory;

    public RegistrationFileServiceImpl(JdbcTemplate jdbc,
            @Value("${app.upload-directory:./uploads}") String directory) {
        this.jdbc = jdbc;
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    @Override
    public String upload(String purpose, MultipartFile file) {
        if (!Set.of("LICENSE", "IDENTITY").contains(purpose)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "注册证件用途必须是 LICENSE 或 IDENTITY");
        }
        return store(purpose, file, null);
    }

    @Override
    public String uploadProduct(MultipartFile file, Long ownerId) {
        if (ownerId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        return store("PRODUCT", file, ownerId);
    }

    // 扩展名和客户端 MIME 类型不可作为依据：实际解码图片，校验格式、体积及像素数量。
    private String store(String purpose, MultipartFile file, Long ownerId) {
        if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片不能为空且不得超过 5 MiB");
        }
        String id = UUID.randomUUID().toString();
        Path destination = directory.resolve(id);
        try {
            byte[] bytes = file.getBytes();
            String contentType;
            try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) throw invalidImage();
                var reader = readers.next();
                try {
                    reader.setInput(stream);
                    String format = reader.getFormatName();
                    if (!format.equalsIgnoreCase("png") && !format.equalsIgnoreCase("jpeg")) throw invalidImage();
                    if ((long) reader.getWidth(0) * reader.getHeight(0) > 20_000_000L) {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片分辨率过大");
                    }
                    if (reader.read(0) == null) throw invalidImage();
                    contentType = format.equalsIgnoreCase("png") ? "image/png" : "image/jpeg";
                } finally { reader.dispose(); }
            }
            Files.createDirectories(directory);
            // 用随机 UUID 命名且禁止覆盖；文件系统不参与数据库事务，登记失败需手动删文件。
            Files.write(destination, bytes, StandardOpenOption.CREATE_NEW);
            try {
                jdbc.update("INSERT INTO uploaded_files(id,purpose,storage_key,content_type,size_bytes,owner_id) VALUES(?,?,?,?,?,?)",
                        id, purpose, id, contentType, bytes.length, ownerId);
            } catch (RuntimeException ex) {
                Files.deleteIfExists(destination);
                throw ex;
            }
            return id;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片无法读取或保存", ex);
        }
    }

    @Override
    // 注册事务中执行条件更新：文件用途必须匹配且尚未绑定；更新不到一行就拒绝注册。
    public void bind(String id, String purpose, Long userId) {
        if (id == null || jdbc.update("UPDATE uploaded_files SET owner_id=? WHERE id=? AND purpose=? AND owner_id IS NULL",
                userId, id, purpose) != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "证件不存在、用途错误或已被绑定，请重新上传");
        }
    }

    private ResponseStatusException invalidImage() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅接受真实 JPEG 或 PNG 图片");
    }
}
