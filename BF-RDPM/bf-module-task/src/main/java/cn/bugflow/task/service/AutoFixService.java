package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.AutoFixResult;
import cn.bugflow.task.dto.ReworkRequest;
import cn.bugflow.task.dto.TaskCreateRequest;
import cn.bugflow.task.dto.TaskResultRequest;
import cn.bugflow.task.entity.FixChatMessage;
import cn.bugflow.task.entity.FixResult;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixChatMessageMapper;
import cn.bugflow.task.mapper.FixTaskMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** 缺陷一键自动修复：建任务、建分支、执行 AI、回传结果 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutoFixService {

    /** 正文上限：数据库字段为 TEXT（约 64KB），12000 字符足以容纳完整 AI 反馈，仅极端超长才兜底截断 */
    private static final int MAX_CONTENT_LEN = 12000;
    /** 错误信息上限 */
    private static final int MAX_ERROR_LEN = 4000;

    private final TaskService taskService;
    private final CursorCliExecutor cursorCliExecutor;
    private final BugMapper bugMapper;
    private final ProjectModuleMapper moduleMapper;
    private final ObjectMapper objectMapper;
    private final FixTaskMapper taskMapper;
    private final FixChatMessageMapper chatMessageMapper;
    private final WorkspaceService workspaceService;
    private final AiProviderService aiProviderService;

    public AutoFixResult autoFix(Long bugId, List<String> acceptance) {
        return autoFix(bugId, acceptance, currentUserId());
    }

    /** 指定触发用户的一键修复（供批量修复、Codex 派单等后台线程调用） */
    public AutoFixResult autoFix(Long bugId, List<String> acceptance, Long userId) {
        log.info("收到一键修复请求 bugId={} userId={}", bugId, userId);
        Bug bug = requireBug(bugId);
        WorkspaceService.Resolved resolved = validateWorkspace(bugId, bug, userId);
        FixTask task = taskService.create(new TaskCreateRequest() {{
            setBugId(bugId);
            setUserId(userId);
            setIdempotencyKey("autofix-" + bugId + "-" + System.currentTimeMillis());
            setAcceptance(acceptance);
        }});
        applyPersonalWorkspace(task, resolved);
        return startAndExecute(task, bug, false, userId, resolved);
    }

    /** 人工复核发现结果不对：基于上一轮任务重新修改，保留历史任务并带上复核意见 */
    public AutoFixResult rework(Long taskId, ReworkRequest req) {
        return rework(taskId, req, currentUserId());
    }

    public AutoFixResult rework(Long taskId, ReworkRequest req, Long userId) {
        log.info("收到重新修复请求 taskId={} userId={}", taskId, userId);
        FixTask previous = taskService.get(taskId);
        Bug bug = requireBug(previous.getBugId());
        WorkspaceService.Resolved resolved = validateWorkspace(previous.getBugId(), bug, userId);
        FixTask task = taskService.rework(taskId, req);
        task.setUserId(userId);
        // 沿用上一轮 Cursor 会话，通过 --resume 保留上下文继续修正，而不是从零开始
        if (StringUtils.hasText(previous.getChatId())) {
            task.setChatId(previous.getChatId());
        }
        taskMapper.updateById(task);
        applyPersonalWorkspace(task, resolved);
        return startAndExecute(task, bug, true, userId, resolved);
    }

    private Long currentUserId() {
        return UserContext.get() == null ? null : UserContext.get().getId();
    }

    /** 个人工作副本覆盖任务默认路径 */
    private void applyPersonalWorkspace(FixTask task, WorkspaceService.Resolved resolved) {
        if (!resolved.isPersonal()) {
            return;
        }
        task.setWorkspace(resolved.getLocalPath());
        taskMapper.updateById(task);
    }

    private Bug requireBug(Long bugId) {
        Bug bug = bugMapper.selectById(bugId);
        if (bug == null) {
            log.warn("修复中止：缺陷不存在 bugId={}", bugId);
            throw new BizException(404, "缺陷不存在");
        }
        return bug;
    }

    private WorkspaceService.Resolved validateWorkspace(Long bugId, Bug bug, Long userId) {
        ProjectModule module = moduleMapper.selectById(bug.getModuleId());
        if (module == null) {
            log.warn("修复中止：缺陷未关联项目 bugId={}", bugId);
            throw new BizException(400, "缺陷未关联项目，请先维护项目配置");
        }
        if (StringUtils.hasText(module.getDefaultProvider())
                && !"cursor".equalsIgnoreCase(module.getDefaultProvider().trim())) {
            throw new BizException(400, "当前项目默认 AI 为 " + module.getDefaultProvider().trim()
                    + "（仅用于只读派单/预留），请到「系统管理 → 项目配置 → AI 与说明书」切换为 Cursor Agent 后再执行修复");
        }
        if (!cursorCliExecutor.isEnabled()) {
            log.warn("修复中止：AI 执行器未启用 bugId={}", bugId);
            throw new BizException(400, "AI 执行器未启用，请在「系统管理 → AI Provider」启用 cursor，或设置环境变量 CURSOR_ENABLED=true");
        }
        WorkspaceService.Resolved resolved = workspaceService.resolve(userId, module.getId(), module.getLocalPath());
        if (!StringUtils.hasText(resolved.getLocalPath())) {
            throw new BizException(400, "未配置本地工作副本路径，请在项目配置或「我的本机工作副本」中维护");
        }
        Path workspace = Path.of(resolved.getLocalPath()).toAbsolutePath().normalize();
        if (!Files.isDirectory(workspace)) {
            log.warn("修复中止：本机工作副本目录不存在 bugId={} 目录={}", bugId, workspace);
            throw new BizException(400, "本机工作副本目录不存在：" + workspace
                    + "（请在当前电脑的后端环境变量 BUGFLOW_LOCAL_PATH 中配置本机目录并重启后端）");
        }
        log.info("使用本机工作副本 bugId={} userId={} 目录={} 来源={}",
                bugId, userId, workspace, resolved.isPersonal() ? "BUGFLOW_LOCAL_PATH" : "项目配置");
        return resolved;
    }

    private AutoFixResult startAndExecute(FixTask task, Bug bug, boolean rework,
                                          Long userId, WorkspaceService.Resolved resolved) {
        Long bugId = bug.getId();
        taskService.assign(task.getId(), "cursor-executor");
        task = taskService.markFixing(task.getId(), "cursor-executor");
        applyPersonalWorkspace(task, resolved);

        AutoFixResult result = new AutoFixResult();
        result.setTask(task);
        result.setChatId(task.getChatId());
        result.setWorkspace(resolved.getLocalPath());
        result.setBranch(task.getWorkBranch());
        Path workspace = Path.of(task.getWorkspace()).toAbsolutePath().normalize();
        result.setWorkspace(workspace.toString());
        String baseBranch = StringUtils.hasText(task.getBaseBranch()) ? task.getBaseBranch().trim() : "main";
        String originalBranch = gitQuiet(workspace, "branch", "--show-current");
        boolean isGitRepo = Boolean.TRUE.equals(gitQuietBool(workspace, "rev-parse", "--is-inside-work-tree"));
        boolean branchCreated = false;

        try {
            log.info("{}开始 bugId={} taskId={} 工作副本={} 基准分支={} 是否Git仓库={}",
                    rework ? "重新修复" : "一键修复", bugId, task.getId(), workspace, baseBranch, isGitRepo);
            // Git 操作全部为可选增强：仅在本地工作副本确实是 Git 仓库时尝试建隔离分支；
            // 不是 Git 仓库、无基准分支、有未提交改动或任何 Git 失败，都只记日志、绝不阻断 Cursor 修改本地文件。
            if (isGitRepo) {
                try {
                    String dirty = git(workspace, "status", "--porcelain");
                    if (StringUtils.hasText(dirty)) {
                        log.warn("工作副本存在未提交改动，跳过建分支，直接在当前状态修改 bugId={} taskId={}", bugId, task.getId());
                    } else {
                        String baseRef = resolveBaseRef(workspace, baseBranch);
                        git(workspace, "checkout", "-B", task.getWorkBranch(), baseRef);
                        branchCreated = true;
                        log.info("已切换工作分支 bugId={} taskId={} 分支={}", bugId, task.getId(), task.getWorkBranch());
                    }
                } catch (Exception gitError) {
                    log.warn("建分支失败，跳过 Git 操作直接修改本地文件 bugId={} taskId={} reason={}",
                            bugId, task.getId(), gitError.getMessage());
                }
            } else {
                log.info("本地工作副本不是 Git 仓库，跳过所有 Git 操作，直接修改本地文件 bugId={} taskId={}", bugId, task.getId());
            }

            // 复用上一轮会话（返工/继续修复），否则新建 Cursor 会话供后续追问续接
            String chatId = task.getChatId();
            boolean resumed = StringUtils.hasText(chatId);
            if (!resumed) {
                chatId = cursorCliExecutor.createChat();
            }
            if (StringUtils.hasText(chatId)) {
                task.setChatId(chatId);
                taskMapper.updateById(task);
                result.setChatId(chatId);
            }
            log.info("{}Cursor 会话 taskId={} chatId={} 续接={}", resumed ? "沿用" : "已建立",
                    task.getId(), chatId, resumed);
            saveMessage(task.getId(), "USER", buildFirstPrompt(bug, task), null, false, null, null);
            saveMessage(task.getId(), "SYSTEM", resumed
                    ? "已沿用上一轮 AI 会话，本轮通过 --resume 保留上下文继续修改；可在下方继续补充条件。"
                    : "已创建 AI 对话会话，可在下方输入框继续补充修改条件。", null, false, null, null);

            long started = System.currentTimeMillis();
            log.info("开始调用 Cursor bugId={} taskId={} 工作副本={} 是否返工={} 会话={}（代码改动在此目录实时发生）",
                    bugId, task.getId(), workspace, rework, chatId);
            String output = cursorCliExecutor.execute(task, bug, chatId);
            ExecutionReport report = parse(output);
            // 首轮可能由 CLI 直接带出 session_id（bridge 模式已预建，这里做兜底）
            String sessionId = findText(parseRoot(output), "session_id", "sessionId");
            if (!StringUtils.hasText(chatId) && StringUtils.hasText(sessionId)) {
                task.setChatId(sessionId);
                taskMapper.updateById(task);
                log.info("已回写 Cursor 会话 taskId={} chatId={}（来自响应）", task.getId(), sessionId);
            }

            // AI Provider 控制台可配置 autoRetryMax（默认 1 次）：
            // 失败时在同一会话里自动续轮一次，把上一轮失败原因带给 Cursor 继续修正。
            int maxRetry = aiProviderService.autoRetryMax();
            int retried = 0;
            while (!isSucceeded(report) && retried < maxRetry) {
                retried++;
                String reason = StringUtils.hasText(report.errorMessage)
                        ? report.errorMessage : "上一轮未产生有效的修复结果";
                String retryPrompt = String.format(
                        "上一轮自动修复未成功（原因：%s）。请基于当前本地工作区已有改动继续修正，" +
                                "严格遵守项目 Agent 说明书与禁止 Git 操作约束；" +
                                "完成后按「修改」「变更文件」「验证建议」三段用中文简明反馈。",
                        truncate(reason, 800));
                saveMessage(task.getId(), "USER", retryPrompt, null, false, null, null);
                log.info("自动续轮重试 taskId={} 第={}次 原因={}", task.getId(), retried, reason);
                output = cursorCliExecutor.run(retryPrompt, workspace.toString(), task.getChatId());
                report = parse(output);
                saveMessage(task.getId(), "ASSISTANT", report.testSummary, report.changedFiles,
                        isSucceeded(report), report.errorMessage, null);
            }
            long durationMs = System.currentTimeMillis() - started;

            // 变更文件与提交列表同样为尽力而为：优先用 Cursor 输出，取不到再用 Git，Git 不可用则留空。
            String changedFiles = StringUtils.hasText(report.changedFiles)
                    ? report.changedFiles : gitQuiet(workspace, "status", "--porcelain");
            String commitList = StringUtils.hasText(report.commitList)
                    ? report.commitList
                    : (isGitRepo ? gitQuiet(workspace, "log", "--pretty=format:%H %s", baseBranch + ".." + task.getWorkBranch()) : "");
            boolean execSucceeded = Boolean.TRUE.equals(report.execSucceeded)
                    || Boolean.TRUE.equals(report.testPassed);
            boolean passed = Boolean.TRUE.equals(report.testPassed);
            String testSummary = StringUtils.hasText(report.testSummary)
                    ? report.testSummary : truncate(output, MAX_CONTENT_LEN);
            String errorMessage = StringUtils.hasText(report.errorMessage)
                    ? report.errorMessage
                    : (execSucceeded ? "AI 已完成代码修改，测试结论需人工复核" : "未检测到有效的修复执行结果，请人工复核");

            TaskResultRequest req = new TaskResultRequest();
            req.setIdempotencyKey("autofix-result-" + task.getId() + "-" + System.currentTimeMillis());
            req.setCommitList(commitList);
            req.setChangedFiles(changedFiles);
            req.setTestSummary(testSummary);
            req.setTestPassed(passed);
            req.setExecSucceeded(execSucceeded);
            req.setDurationMs(durationMs);
            req.setErrorMessage(errorMessage);
            FixResult fixResult = taskService.submitResult(task.getId(), req);

            saveMessage(task.getId(), "ASSISTANT", testSummary, changedFiles, execSucceeded, errorMessage, durationMs);

            result.setResult(fixResult);
            result.setChangedFiles(changedFiles);
            result.setCommitList(commitList);
            result.setTestPassed(passed);
            result.setExecSucceeded(execSucceeded);
            result.setMessage(execSucceeded
                    ? (rework ? "重新修改执行完成，代码已更新，请人工复核后手动提交" : "自动修复执行完成，代码已修改，请人工复核测试后手动提交")
                    : (rework ? "重新修改未产生有效结果，请人工复核" : "自动修复未产生有效结果，请人工复核"));
            log.info("{}执行完毕 bugId={} taskId={} 分支={} 耗时={}ms 执行成功={} 测试通过={} 变更文件={}",
                    rework ? "重新修复" : "一键修复", bugId, task.getId(), task.getWorkBranch(),
                    durationMs, execSucceeded, passed, changedFiles);
        } catch (Exception e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("{}失败，bugId={}, taskId={}, reason={}", rework ? "重新修复" : "自动修复", bugId, task.getId(), message);
            // 仅当本次确实建了工作分支时，失败后才考虑切回；非 Git 仓库或未建分支则不碰 Git。
            if (branchCreated && StringUtils.hasText(originalBranch) && !task.getWorkBranch().equals(originalBranch)) {
                try {
                    String dirty = git(workspace, "status", "--porcelain");
                    if (!StringUtils.hasText(dirty)) {
                        git(workspace, "checkout", originalBranch);
                        log.info("失败后已切回原分支 bugId={} taskId={} 分支={}", bugId, task.getId(), originalBranch);
                    } else {
                        log.warn("失败后保留工作分支（工作区有改动）bugId={} taskId={} 分支={}",
                                bugId, task.getId(), task.getWorkBranch());
                    }
                } catch (Exception checkoutError) {
                    log.warn("失败后切回分支未成功 bugId={} taskId={} reason={}",
                            bugId, task.getId(), checkoutError.getMessage());
                }
            }
            try {
                TaskResultRequest failed = new TaskResultRequest();
                failed.setIdempotencyKey("autofix-result-failed-" + task.getId() + "-" + System.currentTimeMillis());
                failed.setErrorMessage(message);
                failed.setTestPassed(false);
                failed.setTestSummary("自动修复链路失败，未产生有效测试结果");
                FixResult fixResult = taskService.submitResult(task.getId(), failed);
                result.setResult(fixResult);
            } catch (Exception submitError) {
                log.error("自动修复失败结果回写失败，taskId={}", task.getId(), submitError);
            }
            saveMessage(task.getId(), "ASSISTANT", "自动修复链路失败：" + message, null, false, message, null);
            result.setTestPassed(false);
            result.setMessage((rework ? "重新修复失败：" : "自动修复失败：") + message);
        }
        return result;
    }

    /** Cursor 是否已完成执行（subtype=success / is_error=false / testPassed），不等于测试人工通过 */
    private boolean isSucceeded(ExecutionReport report) {
        return report != null && (Boolean.TRUE.equals(report.execSucceeded) || Boolean.TRUE.equals(report.testPassed));
    }

    private String resolveBaseRef(Path workspace, String baseBranch) {
        if (gitSuccess(workspace, "rev-parse", "--verify", "--quiet", baseBranch)) {
            return baseBranch;
        }
        String remoteRef = "refs/remotes/origin/" + baseBranch;
        if (gitSuccess(workspace, "rev-parse", "--verify", "--quiet", remoteRef)) {
            return remoteRef;
        }
        throw new BizException(400, "基准分支不存在：" + baseBranch);
    }

    private boolean gitSuccess(Path workspace, String... args) {
        return Boolean.TRUE.equals(gitQuietBool(workspace, args));
    }

    /** 尽力执行 Git 命令：失败返回 null，绝不阻断主流程（本地代码修改不依赖 Git）。 */
    private String gitQuiet(Path workspace, String... args) {
        try {
            return git(workspace, args);
        } catch (Exception e) {
            log.debug("Git 命令跳过（不影响本地修复）git {} → {}", String.join(" ", args), e.getMessage());
            return null;
        }
    }

    /** 尽力判断 Git 命令是否成功：失败返回 false，绝不抛异常。 */
    private Boolean gitQuietBool(Path workspace, String... args) {
        try {
            git(workspace, args);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String git(Path workspace, String... args) {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(Arrays.asList(args));
        try {
            Process process = new ProcessBuilder(command)
                    .directory(workspace.toFile())
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BizException("Git 命令超时：git " + String.join(" ", args));
            }
            if (process.exitValue() != 0) {
                throw new BizException("Git 命令失败：git " + String.join(" ", args) + " → " + output);
            }
            return output;
        } catch (IOException e) {
            throw new BizException("无法执行 Git，请确认本机已安装 Git 并加入 PATH");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("Git 执行被中断");
        }
    }

    /** 从 Cursor 输出中解析出 JSON 根节点，兼容整段 JSON 与按行 JSON */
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

    private void saveMessage(Long taskId, String role, String content, String changedFiles,
                             Boolean execSucceeded, String errorMessage, Long durationMs) {
        try {
            FixChatMessage msg = new FixChatMessage();
            msg.setTaskId(taskId);
            msg.setRole(role);
            msg.setContent(truncate(content, MAX_CONTENT_LEN));
            msg.setChangedFiles(changedFiles == null ? null : truncate(changedFiles, MAX_CONTENT_LEN));
            msg.setExecSucceeded(Boolean.TRUE.equals(execSucceeded));
            msg.setErrorMessage(errorMessage == null ? null : truncate(errorMessage, MAX_ERROR_LEN));
            msg.setDurationMs(durationMs);
            chatMessageMapper.insert(msg);
        } catch (Exception e) {
            // 对话落库失败不影响主修复链路
            log.warn("对话消息落库失败 taskId={} role={} reason={}", taskId, role, e.getMessage());
        }
    }

    private String buildFirstPrompt(Bug bug, FixTask task) {
        Long displayBugId = bug.getSourceBugId() == null ? bug.getId() : bug.getSourceBugId();
        return String.format("修复缺陷 #%d：%s", displayBugId, bug.getTitle())
                + (StringUtils.hasText(task.getAcceptance()) ? "\n验收标准：" + task.getAcceptance() : "");
    }

    private ExecutionReport parse(String output) {
        ExecutionReport report = new ExecutionReport();
        if (!StringUtils.hasText(output)) {
            return report;
        }
        report.testSummary = truncate(output, MAX_CONTENT_LEN);
        JsonNode root = parseRoot(output);
        if (root != null) {
            report.changedFiles = findText(root, "changedFiles", "changed_files");
            report.commitList = findText(root, "commitList", "commit_list", "commits");
            // Cursor bridge 标准输出：result 字段是修复说明/结论；同时兼容自定义 test_summary。
            String summary = findText(root, "testSummary", "test_summary", "result");
            if (StringUtils.hasText(summary)) {
                // 数据库 test_summary 已是 TEXT，放宽到 12000 字符（约 36KB），
                // 正常 AI 反馈不再被截断；仅在极端超长输出时兜底。
                report.testSummary = truncate(summary, MAX_CONTENT_LEN);
            }
            report.testPassed = findBool(root, "testPassed", "test_passed", "testsPassed");
            // Cursor 标准成功标志：subtype=success 或 is_error=false。
            // 注意：这只代表"AI 已执行并给出修复说明"，不等于"已跑测试通过"，故只作为执行成功判定，
            // 真正的测试结论仍需人工复核（任务进入 LOCAL_FIXED 本地已修复状态）。
            if (report.testPassed == null) {
                String subtype = findText(root, "subtype");
                Boolean isError = findBool(root, "is_error", "isError");
                if ("success".equalsIgnoreCase(subtype) || Boolean.FALSE.equals(isError)) {
                    report.testPassed = true;
                    report.execSucceeded = true;
                }
            }
            report.errorMessage = findText(root, "errorMessage", "error");
        }
        // Cursor CLI 失败时输出的是纯文本（如 resource_exhausted / Connection lost），
        // 没有 JSON 字段可解析。这里识别常见错误，把真实原因带给用户，避免只显示"未解析到测试通过标记"。
        if (!StringUtils.hasText(report.errorMessage)) {
            String detected = detectCliError(output);
            if (detected != null) {
                report.errorMessage = detected;
            }
        }
        return report;
    }

    /** 从 Cursor CLI 文本输出中识别已知错误，返回可读原因；无匹配返回 null。 */
    private String detectCliError(String output) {
        String lower = output.toLowerCase();
        if (lower.contains("resource_exhausted")) {
            return "Cursor 额度不足或服务端限流（resource_exhausted）：请检查 Cursor 账号订阅额度，稍后重试";
        }
        if (lower.contains("connection lost") || lower.contains("retriableerror") || lower.contains("reconnecting")) {
            return "Cursor 服务连接中断（网络或服务临时不可用），请稍后重试";
        }
        if (lower.contains("authentication failed") || lower.contains("invalid or expired")) {
            return "Cursor 登录态失效：请在 Cursor IDE 重新登录后再试";
        }
        if (lower.contains("workspace trust")) {
            return "Cursor 工作区信任校验失败，请确认本地工作副本为可信目录";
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
                if (value != null) {
                    if (value.isTextual()) {
                        return value.asText();
                    }
                    if (value.isArray()) {
                        List<String> values = new ArrayList<>();
                        for (JsonNode item : value) {
                            values.add(item.isTextual() ? item.asText() : item.toString());
                        }
                        return String.join("\n", values);
                    }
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
                if (value != null && value.isTextual()) {
                    String text = value.asText().trim();
                    if ("true".equalsIgnoreCase(text) || "pass".equalsIgnoreCase(text)) {
                        return true;
                    }
                    if ("false".equalsIgnoreCase(text) || "fail".equalsIgnoreCase(text)) {
                        return false;
                    }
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

    private static class ExecutionReport {
        private String changedFiles;
        private String commitList;
        private String testSummary;
        private String errorMessage;
        private Boolean testPassed;
        /** Cursor 执行成功（subtype=success / is_error=false），代码已修改，但测试需人工验证 */
        private Boolean execSucceeded;
    }
}
