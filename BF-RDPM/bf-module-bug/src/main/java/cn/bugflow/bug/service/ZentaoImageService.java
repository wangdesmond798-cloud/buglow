package cn.bugflow.bug.service;

import cn.bugflow.bug.dto.ZentaoConnection;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 禅道问题描述中的图片本地化：
 * 禅道 steps 里的图片形如 {58275.png} 或 file-read-58275.png，浏览器直连禅道需要登录态，
 * 因此同步时下载到本地目录，并把 HTML 中的图片地址改写成本地接口 /api/files/zentao/{name}。
 */
@Slf4j
@Service
public class ZentaoImageService {

    /** 禅道图片文件 ID：{12345.png} / file-read-12345.png / api.php/v1/files/12345 / /api/files/zentao/zentao-12345.png */
    private static final Pattern FILE_ID = Pattern.compile(
            "(?:\\{(\\d+)\\.\\w+\\})|(?:file-read-(\\d+)\\.)|(?:files/(\\d+))|(?:zentao-(\\d+)\\.)");

    private final ZentaoClient zentaoClient;
    private final SharedImageService sharedImageService;

    @Value("${bugflow.upload-dir:${user.dir}/uploads/zentao}")
    private String uploadDir;

    public ZentaoImageService(ZentaoClient zentaoClient, SharedImageService sharedImageService) {
        this.zentaoClient = zentaoClient;
        this.sharedImageService = sharedImageService;
    }

    /**
     * 把 steps HTML 里的禅道图片下载到本地并改写 src，返回可直接在前端渲染的 HTML。
     * 下载失败的图片保留原占位，不影响缺陷文本同步。
     */
    public String localizeImages(String html, ZentaoConnection conn) {
        if (html == null || html.isBlank() || conn == null || !conn.configured()) {
            return html;
        }
        // 1. 先收集所有不重复的文件 ID
        Set<String> fileIds = new LinkedHashSet<>();
        Matcher matcher = FILE_ID.matcher(html);
        while (matcher.find()) {
            String fileId = firstNonBlank(matcher.group(1), matcher.group(2), matcher.group(3), matcher.group(4));
            if (fileId != null) {
                fileIds.add(fileId);
            }
        }
        if (fileIds.isEmpty()) {
            return html;
        }

        // 2. 逐个下载到本地，并把该 fileId 的所有引用形态统一替换为本地地址
        String result = html;
        for (String fileId : fileIds) {
            String localName = "zentao-" + fileId + ".png";
            try {
                ensureLocal(fileId, localName, conn);
                String localUrl = "/api/files/zentao/" + localName;
                result = replaceAllFileRefs(result, fileId, localUrl);
            } catch (Exception e) {
                log.warn("禅道图片本地化失败 fileId={}: {}", fileId, e.getMessage());
            }
        }
        // 去掉禅道图片缩放的 onload 属性，避免与本地样式冲突
        return result.replaceAll("(?i)\\s+onload\\s*=\\s*(?:\"setImageSize\\([^)]*\\)\"|'setImageSize\\([^)]*\\)')", "");
    }

    /** 下载并缓存图片；已存在则跳过 */
    private void ensureLocal(String fileId, String localName, ZentaoConnection conn) throws IOException {
        Path dir = Paths.get(uploadDir);
        Path target = dir.resolve(localName);
        if (Files.exists(target) && target.toFile().length() > 0) {
            return;
        }
        ZentaoClient.FileBytes file;
        try {
            file = zentaoClient.downloadFile(conn, fileId);
            if (file.isEmpty()) {
                throw new IOException("禅道返回空文件");
            }
        } catch (Exception e) {
            // 历史备注里常出现 file-read-{id}.png，老版本禅道需走 session 通道下载
            log.warn("REST 下载禅道图片失败 fileId={}，尝试老版 session 通道: {}", fileId, e.getMessage());
            file = zentaoClient.downloadFileLegacy(conn, fileId);
            if (file.isEmpty()) {
                throw new IOException("禅道返回空文件");
            }
        }
        try {
            Files.createDirectories(dir);
            Files.write(target, file.bytes(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new IOException("写入本地图片失败: " + e.getMessage(), e);
        }
        // 同步者本机落地后同步写入共享库，其他成员本机缺图时可自动拉取
        sharedImageService.save(fileId, localName, "image/png", file.bytes());
    }

    /** 把同一 fileId 的所有引用形态统一替换为本地 URL（含带禅道域名前缀的绝对地址） */
    private String replaceAllFileRefs(String html, String fileId, String localUrl) {
        String result = html;
        result = result.replaceAll("(?i)/api/files/zentao/zentao-" + fileId + "\\.\\w+", localUrl);
        result = result.replaceAll("(?i)https?://[^\\s\"'<>]*?(?:file-read-" + fileId
                + "\\.\\w+|files/" + fileId + "(?![\\d]))[^\\s\"'<>]*", localUrl);
        result = result.replaceAll("\\{" + fileId + "\\.\\w+\\}", localUrl);
        result = result.replaceAll("(?i)file-read-" + fileId + "\\.\\w+", localUrl);
        result = result.replaceAll("(?i)(?:api\\.php/v1/)?files/" + fileId + "(?![\\d])", localUrl);
        return result;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}
