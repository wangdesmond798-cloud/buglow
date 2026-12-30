package cn.bugflow.task.service;

import cn.bugflow.framework.auth.LoginUser;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.TaskComment;
import cn.bugflow.task.dto.TaskProgress;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务留言、验收勾选、执行步骤与批次策略的存储。
 * 启动时只创建缺失的新表，不改动已有表；建表失败时修复主流程照常运行。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskExtraStore {

    private static final int MAX_CONTENT = 4000;

    private static final List<String> DDL = List.of("""
            CREATE TABLE IF NOT EXISTS `fix_task_comment` (
              `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
              `task_id`     BIGINT       NOT NULL                COMMENT '关联修复任务 ID',
              `kind`        VARCHAR(16)  NOT NULL                COMMENT 'COMMENT/APPROVE/FORCE_APPROVE/REJECT/REWORK/SYSTEM',
              `user_id`     BIGINT       DEFAULT NULL            COMMENT '作者账号 ID',
              `author`      VARCHAR(64)  DEFAULT NULL            COMMENT '作者名称',
              `content`     TEXT                                 COMMENT '内容',
              `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
              PRIMARY KEY (`id`),
              KEY `idx_task_id` (`task_id`, `id`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='修复任务留言与复核意见'
            """, """
            CREATE TABLE IF NOT EXISTS `fix_task_extra` (
              `task_id`     BIGINT       NOT NULL                COMMENT '关联修复任务 ID',
              `checks`      TEXT                                 COMMENT '已勾选的验收项（JSON 数组）',
              `progress`    MEDIUMTEXT                           COMMENT 'AI 执行步骤（JSON 数组）',
              `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
              PRIMARY KEY (`task_id`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='修复任务扩展信息'
            """, """
            CREATE TABLE IF NOT EXISTS `fix_batch_extra` (
              `batch_id`    BIGINT       NOT NULL                COMMENT '关联批次 ID',
              `fail_policy` VARCHAR(16)  NOT NULL DEFAULT 'CONTINUE' COMMENT 'CONTINUE=失败后继续 / STOP=失败即停',
              `sort_policy` VARCHAR(16)  NOT NULL DEFAULT 'PRIORITY' COMMENT 'PRIORITY=优先级优先 / SELECTED=勾选顺序',
              PRIMARY KEY (`batch_id`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='批量修复扩展设置'
            """);

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private volatile boolean ready;

    @PostConstruct
    void init() {
        try {
            DDL.forEach(jdbc::execute);
            ready = true;
        } catch (Exception e) {
            // 账号没有建表权限但表已存在时仍可使用
            try {
                jdbc.queryForList("SELECT 1 FROM fix_task_comment LIMIT 1");
                jdbc.queryForList("SELECT 1 FROM fix_task_extra LIMIT 1");
                jdbc.queryForList("SELECT 1 FROM fix_batch_extra LIMIT 1");
                ready = true;
            } catch (Exception missing) {
                log.error("自动创建任务扩展表失败，请手动执行 sql/patch_task_workflow.sql：{}", e.getMessage());
            }
        }
    }

    public boolean isReady() {
        return ready;
    }

    private void requireReady() {
        if (!ready) {
            throw new BizException(503, "任务扩展表不可用，请联系管理员执行 sql/patch_task_workflow.sql 并重启后端");
        }
    }

    public List<TaskComment> comments(Long taskId) {
        if (!ready) {
            return List.of();
        }
        return jdbc.query("SELECT id, task_id, kind, user_id, author, content, created_at FROM fix_task_comment "
                + "WHERE task_id = ? ORDER BY id", (rs, i) -> {
            TaskComment c = new TaskComment();
            c.setId(rs.getLong("id"));
            c.setTaskId(rs.getLong("task_id"));
            c.setKind(rs.getString("kind"));
            long uid = rs.getLong("user_id");
            c.setUserId(rs.wasNull() ? null : uid);
            c.setAuthor(rs.getString("author"));
            c.setContent(rs.getString("content"));
            c.setCreatedAt(rs.getObject("created_at", LocalDateTime.class));
            return c;
        }, taskId);
    }

    public void addComment(Long taskId, String content) {
        if (!StringUtils.hasText(content)) {
            throw new BizException(400, "留言内容不能为空");
        }
        if (content.trim().length() > MAX_CONTENT) {
            throw new BizException(400, "留言不能超过 " + MAX_CONTENT + " 字");
        }
        requireReady();
        insert(taskId, "COMMENT", content.trim(), UserContext.get());
    }

    /** 记录复核、返工等操作；失败不影响主流程 */
    public void record(Long taskId, String kind, String content) {
        if (!ready) {
            return;
        }
        try {
            insert(taskId, kind, content, "SYSTEM".equals(kind) ? null : UserContext.get());
        } catch (Exception e) {
            log.warn("写入任务记录失败 taskId={} kind={} reason={}", taskId, kind, e.getMessage());
        }
    }

    private void insert(Long taskId, String kind, String content, LoginUser user) {
        String author = user == null ? ("SYSTEM".equals(kind) ? "系统" : "用户")
                : (StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername());
        String text = content == null ? "" : content;
        if (text.length() > MAX_CONTENT) {
            text = text.substring(0, MAX_CONTENT) + "…";
        }
        if (author != null && author.length() > 64) {
            author = author.substring(0, 64);
        }
        jdbc.update("INSERT INTO fix_task_comment (task_id, kind, user_id, author, content, created_at) VALUES (?,?,?,?,?,?)",
                taskId, kind, user == null ? null : user.getId(), author, text, LocalDateTime.now());
    }

    public List<String> checks(Long taskId) {
        return readJson("checks", taskId, new TypeReference<>() { });
    }

    public void saveChecks(Long taskId, List<String> ids) {
        requireReady();
        writeJson("checks", taskId, ids);
    }

    public List<TaskProgress.Step> progress(Long taskId) {
        return readJson("progress", taskId, new TypeReference<>() { });
    }

    public void saveProgress(Long taskId, List<TaskProgress.Step> steps) {
        if (!ready) {
            return;
        }
        try {
            writeJson("progress", taskId, steps);
        } catch (Exception e) {
            log.warn("保存执行步骤失败 taskId={} reason={}", taskId, e.getMessage());
        }
    }

    /** 返回 [失败策略, 排序方式]；没有记录时返回 null */
    public String[] batchPolicy(Long batchId) {
        if (!ready) {
            return null;
        }
        List<String[]> rows = jdbc.query("SELECT fail_policy, sort_policy FROM fix_batch_extra WHERE batch_id = ?",
                (rs, i) -> new String[]{rs.getString(1), rs.getString(2)}, batchId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void saveBatchPolicy(Long batchId, String failPolicy, String sortPolicy) {
        if (!ready) {
            return;
        }
        try {
            jdbc.update("INSERT INTO fix_batch_extra (batch_id, fail_policy, sort_policy) VALUES (?,?,?)",
                    batchId, failPolicy, sortPolicy);
        } catch (Exception e) {
            log.warn("保存批次策略失败 batchId={} reason={}", batchId, e.getMessage());
        }
    }

    private <T> List<T> readJson(String column, Long taskId, TypeReference<List<T>> type) {
        if (!ready) {
            return List.of();
        }
        try {
            List<String> rows = jdbc.query("SELECT `" + column + "` FROM fix_task_extra WHERE task_id = ?",
                    (rs, i) -> rs.getString(1), taskId);
            if (rows.isEmpty() || !StringUtils.hasText(rows.get(0))) {
                return List.of();
            }
            return objectMapper.readValue(rows.get(0), type);
        } catch (Exception e) {
            log.warn("读取任务扩展信息失败 taskId={} column={} reason={}", taskId, column, e.getMessage());
            return List.of();
        }
    }

    private void writeJson(String column, Long taskId, Object value) {
        String json;
        try {
            json = objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BizException(500, "保存任务扩展信息失败");
        }
        jdbc.update("INSERT INTO fix_task_extra (task_id, `" + column + "`) VALUES (?, ?) "
                + "ON DUPLICATE KEY UPDATE `" + column + "` = VALUES(`" + column + "`)", taskId, json);
    }
}
