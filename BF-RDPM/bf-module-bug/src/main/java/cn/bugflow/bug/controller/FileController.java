package cn.bugflow.bug.controller;

import cn.bugflow.framework.common.BizException;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 禅道同步下来的本地附件（问题描述截图）访问入口 */
@Slf4j
@RestController
@RequestMapping("/api/files")
public class FileController {

    @Value("${bugflow.upload-dir:${user.dir}/uploads/zentao}")
    private String uploadDir;

    @GetMapping("/zentao/{name}")
    public void zentaoImage(@PathVariable String name, HttpServletResponse response) {
        // 只允许简单文件名，防止目录穿越
        if (!name.matches("[A-Za-z0-9._-]+")) {
            throw new BizException(400, "非法文件名");
        }
        Path file = Paths.get(uploadDir).resolve(name).normalize();
        if (!Files.exists(file) || !Files.isRegularFile(file)) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        response.setContentType(MediaType.IMAGE_PNG_VALUE);
        response.setHeader("Cache-Control", "public, max-age=86400");
        try {
            Files.copy(file, response.getOutputStream());
        } catch (IOException e) {
            log.warn("读取本地图片失败 {}: {}", name, e.getMessage());
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }
}
