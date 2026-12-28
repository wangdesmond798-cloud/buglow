package cn.bugflow.bug.service;

import cn.bugflow.bug.entity.ZentaoImage;
import cn.bugflow.bug.mapper.ZentaoImageMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 禅道截图共享二进制存储：
 * 当前架构下成员之间只有 MySQL 共享，截图文件仅落在同步者本机无法被其他人的 Cursor 读取。
 * 因此同步下载后同时写入共享表 zentao_image；本机打开图片或调用 Cursor 前从共享表按需落地本机缓存。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SharedImageService {

    private static final Pattern LOCAL_NAME = Pattern.compile("^zentao-(\\d+)\\.[A-Za-z0-9]+$");

    private final ZentaoImageMapper imageMapper;

    @Value("${bugflow.upload-dir:${user.dir}/uploads/zentao}")
    private String uploadDir;

    /** 同步下载成功后写入共享库；失败只告警，不阻塞同步主流程 */
    public void save(String fileId, String fileName, String contentType, byte[] bytes) {
        if (bytes == null || bytes.length == 0) return;
        try {
            ZentaoImage existing = imageMapper.selectOne(new LambdaQueryWrapper<ZentaoImage>()
                    .eq(ZentaoImage::getFileName, fileName).last("LIMIT 1"));
            ZentaoImage row = existing == null ? new ZentaoImage() : existing;
            row.setFileId(fileId);
            row.setFileName(fileName);
            row.setContentType(contentType == null || contentType.isBlank() ? contentTypeOf(fileName) : contentType);
            row.setContent(bytes);
            row.setByteSize(bytes.length);
            if (existing == null) {
                imageMapper.insert(row);
            } else {
                imageMapper.updateById(row);
            }
        } catch (Exception e) {
            log.warn("截图写入共享库失败 fileName={} size={}: {}", fileName, bytes.length, e.getMessage());
        }
    }

    /** 共享库当前截图总数 */
    public int count() {
        try {
            return Math.toIntExact(imageMapper.selectCount(null));
        } catch (Exception e) {
            log.warn("统计共享截图数量失败: {}", e.getMessage());
            return 0;
        }
    }

    /** 从共享库读取图片二进制；不存在返回 null */
    public byte[] load(String fileName) {
        try {
            ZentaoImage row = imageMapper.selectOne(new LambdaQueryWrapper<ZentaoImage>()
                    .eq(ZentaoImage::getFileName, fileName).last("LIMIT 1"));
            return row == null ? null : row.getContent();
        } catch (Exception e) {
            log.warn("从共享库读取截图失败 fileName={}: {}", fileName, e.getMessage());
            return null;
        }
    }

    /** 确保图片在当前电脑存在：本机缓存优先，否则从共享库落地；返回本机绝对路径，均缺失返回 null */
    public Path ensureLocal(String fileName) {
        if (fileName == null || !fileName.matches("[A-Za-z0-9._-]+")) return null;
        Path dir = localDir();
        Path target = dir.resolve(fileName).normalize();
        if (Files.isRegularFile(target) && target.toFile().length() > 0) {
            return target.toAbsolutePath().normalize();
        }
        byte[] bytes = load(fileName);
        if (bytes == null || bytes.length == 0) return null;
        try {
            Files.createDirectories(dir);
            Files.write(target, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            log.info("已从共享库落地截图 {} ({} bytes)", fileName, bytes.length);
            return target.toAbsolutePath().normalize();
        } catch (IOException e) {
            log.warn("共享库截图落地本机失败 fileName={}: {}", fileName, e.getMessage());
            return null;
        }
    }

    /** 把当前电脑 uploads 目录里的已有截图回填共享库（幂等，只补共享库缺失的） */
    public int shareLocalDirectory() {
        Path dir = localDir();
        if (!Files.isDirectory(dir)) return 0;
        Set<String> shared;
        try {
            shared = new HashSet<>(imageMapper.selectList(new LambdaQueryWrapper<ZentaoImage>()
                    .select(ZentaoImage::getFileName)).stream().map(ZentaoImage::getFileName).toList());
        } catch (Exception e) {
            log.warn("读取共享截图清单失败: {}", e.getMessage());
            return 0;
        }
        int uploaded = 0;
        try (var stream = Files.list(dir)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                String name = file.getFileName().toString();
                Matcher m = LOCAL_NAME.matcher(name);
                if (!m.matches() || shared.contains(name)) continue;
                try {
                    byte[] bytes = Files.readAllBytes(file);
                    if (bytes.length == 0) continue;
                    save(m.group(1), name, contentTypeOf(name), bytes);
                    shared.add(name);
                    uploaded++;
                } catch (Exception e) {
                    log.warn("回填本机截图失败 {}: {}", name, e.getMessage());
                }
            }
        } catch (IOException e) {
            log.warn("扫描本机截图目录失败: {}", e.getMessage());
        }
        log.info("本机截图回填共享库完成，新增 {} 张", uploaded);
        return uploaded;
    }

    private Path localDir() {
        return Paths.get(uploadDir == null || uploadDir.isBlank() ? "uploads/zentao" : uploadDir);
    }

    private String contentTypeOf(String name) {
        String lower = name.toLowerCase();
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        return "image/png";
    }
}
