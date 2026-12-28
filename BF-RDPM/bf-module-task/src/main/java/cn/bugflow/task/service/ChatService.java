package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.ChatRequest;
import cn.bugflow.task.dto.ChatResponse;
import cn.bugflow.task.entity.FixChatMessage;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixChatMessageMapper;
import cn.bugflow.task.mapper.FixTaskMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** AI 修复对话：查看历史、在同一 Cursor 会话中追加修改条件 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    /** 正文上限：数据库字段为 TEXT（约 64KB），12000 字符足以容纳完整 AI 反馈，仅极端超长才兜底截断 */
    private static final int MAX_CONTENT_LEN = 12000;
    /** 错误信息上限 */
    private static final int MAX_ERROR_LEN = 4000;

    private final FixTaskMapper taskMapper;
    private final FixChatMessageMapper chatMessageMapper;
    private final TaskService taskService;
    private final CursorCliExecutor cursorCliExecutor;
    private final ObjectMapper objectMapper;
    private final WorkspaceService workspaceService;
    private final BugMapper bugMapper;

    public List<FixChatMessage> history(Long taskId) {
        requireTask(taskId);
        return chatMessageMapper.selectList(Wrappers.<FixChatMessage>lambdaQuery()
                .eq(FixChatMessage::getTaskId, taskId)
                .orderByAsc(FixChatMessage::getId));
    }

    public ChatResponse send(Long taskId, ChatRequest req) {
        FixTask task = requireTask(taskId);
        if (req == null || !StringUtils.hasText(req.getMessage())) {
            throw new BizException(400, "消息内容不能为空");
        }
        if (!cursorCliExecutor.isEnabled()) {
            throw new BizException(400, "AI 执行器未启用，请设置 CURSOR_ENABLED=true 并重启后端");
        }
        Long userId = UserContext.get() == null ? null : UserContext.get().getId();
        Bug bug = bugMapper.selectById(task.getBugId());
        Long moduleId = bug == null ? null : bug.getModuleId();
        WorkspaceService.Resolved resolved = workspaceService.resolve(userId, moduleId, task.getWorkspace());
        String workspace = resolved.getLocalPath();
        if (!StringUtils.hasText(workspace) || !Files.isDirectory(Path.of(workspace))) {
            throw new BizException(400, "本机工作副本目录不存在：" + workspace);
        }
        // 以当前本机配置路径为准，保证追问始终在发起人的本地副本中执行
        if (!workspace.equals(task.getWorkspace())) {
            task.setWorkspace(workspace);
            taskMapper.updateById(task);
        }
        String userMessage = req.getMessage().trim();
        save(taskId, "USER", userMessage, null, false, null, null);
        log.info("对话追问 taskId={} chatId={} 本机工作副本={} 内容={}",
                taskId, task.getChatId(), workspace, userMessage);

        long started = System.currentTimeMillis();
        String output = cursorCliExecutor.chat(task, userMessage);
        long durationMs = System.currentTimeMillis() - started;
        JsonNode root = parseRoot(output);
        String summary = findText(root, "result", "testSummary", "test_summary");
        String changedFiles = findText(root, "changedFiles", "changed_files");
        Boolean execSucceeded = Boolean.TRUE.equals(findBool(root, "is_error")) ? false
                : ("success".equalsIgnoreCase(findText(root, "subtype")) || Boolean.FALSE.equals(findBool(root, "is_error")));
        String errorMessage = findText(root, "error", "errorMessage");
        if (!StringUtils.hasText(summary)) {
            summary = truncate(output, MAX_CONTENT_LEN);
        }
        if (!StringUtils.hasText(changedFiles)) {
            changedFiles = "";
        }

        save(taskId, "ASSISTANT", summary, changedFiles, execSucceeded, errorMessage, durationMs);

        // 会话可能由 Cursor 响应带出 session_id，回写供后续轮次继续使用
        String sessionId = findText(root, "session_id", "sessionId");
        if (!StringUtils.hasText(task.getChatId()) && StringUtils.hasText(sessionId)) {
            task.setChatId(sessionId);
            taskMapper.updateById(task);
        }

        ChatResponse response = new ChatResponse();
        response.setTaskId(taskId);
        response.setContent(summary);
        response.setChangedFiles(changedFiles);
        response.setExecSucceeded(execSucceeded);
        response.setErrorMessage(errorMessage);
        response.setDurationMs(durationMs);
        response.setChatId(task.getChatId());
        return response;
    }

    private FixTask requireTask(Long taskId) {
        FixTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(404, "任务不存在");
        }
        return task;
    }

    private void save(Long taskId, String role, String content, String changedFiles,
                      Boolean execSucceeded, String errorMessage, Long durationMs) {
        FixChatMessage msg = new FixChatMessage();
        msg.setTaskId(taskId);
        msg.setRole(role);
        msg.setContent(truncate(content, MAX_CONTENT_LEN));
        msg.setChangedFiles(changedFiles == null ? null : truncate(changedFiles, MAX_CONTENT_LEN));
        msg.setExecSucceeded(Boolean.TRUE.equals(execSucceeded));
        msg.setErrorMessage(errorMessage == null ? null : truncate(errorMessage, MAX_ERROR_LEN));
        msg.setDurationMs(durationMs);
        chatMessageMapper.insert(msg);
    }

    private JsonNode parseRoot(String output) {
        if (!StringUtils.hasText(output)) {
            return null;
        }
        try {
            return objectMapper.readTree(output);
        } catch (Exception ignored) {
            for (String line : output.split("\\R")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("{")) {
                    continue;
                }
                try {
                    JsonNode node = objectMapper.readTree(trimmed);
                    if (node != null) {
                        return node;
                    }
                } catch (Exception ignoredLine) {
                    // 继续找下一行 JSON
                }
            }
        }
        return null;
    }

    private String findText(JsonNode node, String... names) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            for (String name : names) {
                JsonNode value = node.get(name);
                if (value != null && value.isTextual()) {
                    return value.asText();
                }
            }
            for (JsonNode child : node) {
                String found = findText(child, names);
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String found = findText(child, names);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private Boolean findBool(JsonNode node, String... names) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            for (String name : names) {
                JsonNode value = node.get(name);
                if (value != null && value.isBoolean()) {
                    return value.asBoolean();
                }
            }
            for (JsonNode child : node) {
                Boolean found = findBool(child, names);
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                Boolean found = findBool(child, names);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "\n...（已截断）";
    }
}
