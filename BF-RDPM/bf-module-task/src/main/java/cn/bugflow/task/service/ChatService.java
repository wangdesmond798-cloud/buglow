package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.ChatRequest;
import cn.bugflow.task.dto.ChatResponse;
import cn.bugflow.task.dto.TaskProgress;
import cn.bugflow.task.entity.FixChatMessage;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixChatMessageMapper;
import cn.bugflow.task.mapper.FixTaskMapper;
import cn.bugflow.task.snapshot.ChangeSnapshotService;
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
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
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
    private final AiExecutorRouter executorRouter;
    private final ObjectMapper objectMapper;
    private final WorkspaceService workspaceService;
    private final BugMapper bugMapper;
    private final ChangeSnapshotService snapshotService;
    private final WorkspaceQueue queue;
    private final TaskProgressService progressService;
    private final TaskExtraStore store;

    public List<FixChatMessage> history(Long taskId) {
        // 对话与 Orca 会话句柄绑定本机执行归属，跨账号访问会读到或触发他人的工作树
        taskService.requireOwned(taskId);
        List<FixChatMessage> msgs = new ArrayList<>(chatMessageMapper.selectList(
                Wrappers.<FixChatMessage>lambdaQuery()
                        .eq(FixChatMessage::getTaskId, taskId)
                        .orderByAsc(FixChatMessage::getId)));
        // 兼容改造前已落库到 fix_task_extra 的执行步骤，让历史任务也能在对话中看到完整过程
        boolean hasSteps = msgs.stream().anyMatch(m -> "STEP".equals(m.getRole()));
        if (!hasSteps) {
            List<TaskProgress.Step> steps = store.progress(taskId);
            if (steps != null && !steps.isEmpty()) {
                for (TaskProgress.Step s : steps) {
                    FixChatMessage m = new FixChatMessage();
                    m.setTaskId(taskId);
                    m.setRole("STEP");
                    m.setContent(s.getText());
                    m.setCreatedAt(LocalDateTime.ofInstant(Instant.ofEpochMilli(s.getAt()), ZoneId.systemDefault()));
                    msgs.add(m);
                }
                msgs.sort(Comparator.comparing(
                        m -> m.getCreatedAt() == null ? LocalDateTime.MIN : m.getCreatedAt()));
            }
        }
        return msgs;
    }

    public ChatResponse send(Long taskId, ChatRequest req) {
        FixTask task = taskService.requireOwned(taskId);
        if ("CANCELLED".equals(task.getStatus())) {
            throw new BizException(409, "该任务的修改已取消，请重新发起修复");
        }
        if (TaskService.SUPERSEDED.equals(taskService.get(taskId).getStatus())) {
            throw new BizException(409, "该任务已被新一轮替代，请在最新一轮任务中继续对话");
        }
        if (req == null || !StringUtils.hasText(req.getMessage())) {
            throw new BizException(400, "消息内容不能为空");
        }
        AiExecutor executor = executorRouter.forTask(task);
        if (!executor.isEnabled()) {
            throw new BizException(400, "AI 执行器未启用（" + executor.code() + "），请在「系统管理 → AI Provider」启用后重试");
        }
        Long userId = UserContext.get() == null ? null : UserContext.get().getId();
        Bug bug = bugMapper.selectById(task.getBugId());
        Long moduleId = bug == null ? null : bug.getModuleId();
        // Orca 任务的工作目录是已建立的独立 worktree，不能被本机 BUGFLOW_LOCAL_PATH 覆盖
        String workspace = "orca".equals(executor.code()) && StringUtils.hasText(task.getWorkspace())
                ? task.getWorkspace()
                : workspaceService.resolve(userId, moduleId, task.getWorkspace()).getLocalPath();
        if (!StringUtils.hasText(workspace) || !Files.isDirectory(Path.of(workspace))) {
            throw new BizException(400, "本机工作副本目录不存在：" + workspace);
        }
        // 追问是同步请求，目录被占用时直接提示，不让页面长时间等待
        WorkspaceQueue.Ticket ticket = queue.tryAcquire(workspace);
        if (ticket == null) {
            throw new BizException(409, "该工作副本正在执行其他修复任务，请等任务结束后再发送");
        }
        try {
            return sendLocked(taskId, requireTask(taskId), workspace, req.getMessage().trim());
        } finally {
            ticket.release();
        }
    }

    private ChatResponse sendLocked(Long taskId, FixTask task, String workspace, String userMessage) {
        // 以当前本机配置路径为准，保证追问始终在发起人的本地副本中执行
        if (!workspace.equals(task.getWorkspace())) {
            task.setWorkspace(workspace);
            taskMapper.updateById(task);
        }
        // 追问产生的改动并入该任务的快照；没有快照的历史任务不补建
        ChangeSnapshotService.Capture capture = snapshotService.begin(task, Path.of(workspace), false);
        long started;
        String output;
        AiExecutor executor = executorRouter.forTask(task);
        AiStepListener listener = new AiStepListener(s -> progressService.step(taskId, s));
        try {
            executor.listen(listener);
            save(taskId, "USER", userMessage, null, false, null, null);
            log.info("对话追问 provider={} taskId={} chatId={} 本机工作副本={} 内容={}",
                    executor.code(), taskId, task.getChatId(), workspace, userMessage);
            started = System.currentTimeMillis();
            output = executor.chat(task, userMessage);
        } finally {
            executor.listen(null);
            snapshotService.finish(capture);
        }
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
            changedFiles = String.join("\n", listener.editedFiles());
        }
        if (!execSucceeded && !StringUtils.hasText(errorMessage) && FixGate.isQuotaExhausted(output)) {
            errorMessage = "AI 额度已用尽，请检查对应 Provider 账号订阅额度";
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
