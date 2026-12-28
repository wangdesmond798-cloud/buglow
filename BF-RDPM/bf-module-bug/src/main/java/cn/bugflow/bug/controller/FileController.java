package cn.bugflow.bug.controller;

import cn.bugflow.bug.service.SharedImageService;
import cn.bugflow.framework.common.BizException;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** 禅道同步下来的附件访问入口：本机缓存优先，缺图时从共享库自动落地 */
@Slf4j
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    private final SharedImageService sharedImageService;

    @GetMapping("/zentao/{name}")
    public void zentaoImage(@PathVariable String name, HttpServletResponse response) {
        // 只允许简单文件名，防止目录穿越
        if (!name.matches("[A-Za-z0-9._-]+")) {
            throw new BizException(400, "非法文件名");
        }
        Path file = sharedImageService.ensureLocal(name);
        if (file == null) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String lower = name.toLowerCase();
        String contentType = lower.endsWith(".jpg") || lower.endsWith(".jpeg") ? MediaType.IMAGE_JPEG_VALUE
                : lower.endsWith(".gif") ? MediaType.IMAGE_GIF_VALUE
                : lower.endsWith(".webp") ? "image/webp" : MediaType.IMAGE_PNG_VALUE;
        response.setContentType(contentType);
        response.setHeader("Cache-Control", "public, max-age=86400");
        try {
            Files.copy(file, response.getOutputStream());
        } catch (IOException e) {
            log.warn("读取本地图片失败 {}: {}", name, e.getMessage());
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    /** 把当前电脑已有的同步截图回填共享库（幂等，供其他成员按需落地） */
    @PostMapping("/zentao/share-local")
    public Map<String, Object> shareLocal() {
        return Map.of("uploaded", sharedImageService.shareLocalDirectory());
    }
}
