package cn.bugflow.task.service;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 本机工作副本解析。
 * 架构：每位成员都在自己电脑上运行后端与 Cursor，只有数据库部署在服务器共享。
 * 执行目录由本机后端的 ai.cursor.local-path（环境变量 BUGFLOW_LOCAL_PATH）决定，
 * 未配置时回退项目级默认目录；绝不把本机路径或心跳写入共享数据库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkspaceService {

    @Value("${ai.cursor.local-path:}")
    private String localPathOverride;

    /** 解析当前本机后端应使用的工作副本路径 */
    public Resolved resolve(Long userId, Long moduleId, String projectLocalPath) {
        String envPath = localPathOverride == null ? "" : localPathOverride.trim();
        if (StringUtils.hasText(envPath)) {
            return new Resolved(envPath, true, true, null);
        }
        return new Resolved(projectLocalPath, false, true, null);
    }

    /** 供前端展示的本机执行位置信息（只读，不写共享库） */
    public Map<String, Object> localInfo(String projectLocalPath) {
        Resolved resolved = resolve(null, null, projectLocalPath);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("localPath", resolved.getLocalPath());
        info.put("source", resolved.isPersonal() ? "env" : "project");
        info.put("machineName", System.getenv("COMPUTERNAME") != null ? System.getenv("COMPUTERNAME") : "本机");
        info.put("personal", resolved.isPersonal());
        return info;
    }

    @Data
    public static class Resolved {
        private String localPath;
        /** true=来自本机 BUGFLOW_LOCAL_PATH 覆盖；false=项目默认目录 */
        private boolean personal;
        /** 本机 Cursor 始终可执行 */
        private boolean agentOnline;
        /** 兼容旧字段，恒为 null */
        private Object workspace;

        public Resolved(String localPath, boolean personal, boolean agentOnline, Object workspace) {
            this.localPath = localPath;
            this.personal = personal;
            this.agentOnline = agentOnline;
            this.workspace = workspace;
        }
    }
}
