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
import cn.bugflow.task.snapshot.ChangeSnapshotService;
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
    private final AiExecutorRouter executorRouter;
    private final BugMapper bugMapper;
    private final ProjectModuleMapper moduleMapper;
    private final ObjectMapper objectMapper;
    private final FixTaskMapper taskMapper;
    private final FixChatMessageMapper chatMessageMapper;
    private final WorkspaceService workspaceService;
    private final AiProviderService aiProviderService;
    private final ChangeSnapshotService snapshotService;
    private final WorkspaceQueue queue;
    private final TaskProgressService progressService;
    private final RunJournal journal;
    /** 串行化本机的建任务过程，避免同一缺陷被并发创建两条任务 */
    private final Object createLock = new Object();

    public AutoFixResult autoFix(Long bugId, List<String> acceptance) {
        return autoFix(bugId, acceptance, currentUserId());
    }

    /** 指定触发用户的一键修复（供批量修复、Codex 派单等后台线程调用） */
    public AutoFixResult autoFix(Long bugId, List<String> acceptance, Long userId) {
        return autoFix(bugId, acceptance, userId, () -> false);
    }

    /** 同步执行：先等到工作副本空闲再建任务；cancelled 为 true 时放弃并返回 null */
    public AutoFixResult autoFix(Long bugId, List<String> acceptance, Long userId,
                                 java.util.function.BooleanSupplier cancelled) {
        log.info("收到一键修复请求 bugId={} userId={}", bugId, userId);
        Bug bug = requireBug(bugId);
        FixGate.check(bug);
        WorkspaceService.Resolved resolved = validateWorkspace(bugId, bug, userId);
        WorkspaceQueue.Ticket ticket = queue.acquire(resolved.getLocalPath());
        try {
            if (cancelled.getAsBoolean()) {
                return null;
            }
            FixTask task = createTask(bugId, acceptance, userId);
            return runNow(task, bug, false, userId, resolved, ticket);
        } finally {
            ticket.release();
        }
    }

    /** 后台执行：校验并建任务后立即返回，同一工作副本上的任务排队串行 */
    public AutoFixResult autoFixAsync(Long bugId, List<String> acceptance) {
        Long userId = currentUserId();
        log.info("收到后台一键修复请求 bugId={} userId={}", bugId, userId);
        Bug bug = requireBug(bugId);
        FixGate.check(bug);
        WorkspaceService.Resolved resolved = validateWorkspace(bugId, bug, userId);
        return enqueue(createTask(bugId, acceptance, userId), bug, false, userId, resolved);
    }

    /** 人工复核发现结果不对：基于上一轮任务重新修改，保留历史任务并带上复核意见 */
    public AutoFixResult rework(Long taskId, ReworkRequest req) {
        return rework(taskId, req, currentUserId());
    }

    public AutoFixResult rework(Long taskId, ReworkRequest req, Long userId) {
        log.info("收到重新修复请求 taskId={} userId={}", taskId, userId);
        FixTask previous = taskService.requireOwned(taskId);
        Bug bug = requireBug(previous.getBugId());
        FixGate.check(bug);
        WorkspaceService.Resolved resolved = validateWorkspace(previous.getBugId(), bug, userId);
        WorkspaceQueue.Ticket ticket = queue.acquire(resolved.getLocalPath());
        try {
            return runNow(createRework(previous, req, userId), bug, true, userId, resolved, ticket);
        } finally {
            ticket.release();
        }
    }

    public AutoFixResult reworkAsync(Long taskId, ReworkRequest req) {
        Long userId = currentUserId();
        log.info("收到后台重新修复请求 taskId={} userId={}", taskId, userId);
        FixTask previous = taskService.requireOwned(taskId);
        Bug bug = requireBug(previous.getBugId());
        FixGate.check(bug);
        WorkspaceService.Resolved resolved = validateWorkspace(previous.getBugId(), bug, userId);
        return enqueue(createRework(previous, req, userId), bug, true, userId, resolved);
    }

    private FixTask createTask(Long bugId, List<String> acceptance, Long userId) {
        synchronized (createLock) {
            TaskCreateRequest req = new TaskCreateRequest();
            req.setBugId(bugId);
            req.setUserId(userId);
            req.setIdempotencyKey("autofix-" + bugId + "-" + System.currentTimeMillis());
            req.setAcceptance(acceptance);
            FixTask task = taskService.create(req);
            track(task);
            return task;
        }
    }

    private FixTask createRework(FixTask previous, ReworkRequest req, Long userId) {
        synchronized (createLock) {
            FixTask task = taskService.rework(previous.getId(), req);
            track(task);
            task.setUserId(userId);
            // 沿用上一轮 AI 会话（Cursor 通过 --resume、Orca 通过既有终端句柄）保留上下文继续修正
            if (StringUtils.hasText(previous.getChatId())) {
                task.setChatId(previous.getChatId());
            }
            try {
                taskMapper.updateById(task);
            } catch (RuntimeException e) {
                untrack(task.getId());
                throw e;
            }
            return task;
        }
    }

    private void track(FixTask task) {
        taskService.markRunning(task.getId());
        journal.add(RunJournal.TASK, task.getId(), task.getIdempotencyKey());
    }

    private void untrack(Long taskId) {
        taskService.markStopped(taskId);
        journal.remove(RunJournal.TASK, taskId);
    }

    private AutoFixResult runNow(FixTask task, Bug bug, boolean rework, Long userId,
                                 WorkspaceService.Resolved resolved, WorkspaceQueue.Ticket ticket) {
        progressService.open(task, bug, rework, ticket);
        return runTracked(task, bug, rework, userId, resolved);
    }

    private AutoFixResult enqueue(FixTask task, Bug bug, boolean rework, Long userId,
                                  WorkspaceService.Resolved resolved) {
        WorkspaceQueue.Ticket ticket = queue.reserve(resolved.getLocalPath());
        progressService.open(task, bug, rework, ticket);
        int ahead = ticket.ahead();
        if (ahead > 0) {
            progressService.step(task.getId(), "工作副本正被占用，排队等待");
        }
        AutoFixResult accepted = new AutoFixResult();
        accepted.setTask(task);
        accepted.setAsync(true);
        accepted.setChatId(task.getChatId());
        accepted.setWorkspace(resolved.getLocalPath());
        accepted.setBranch(task.getWorkBranch());
        accepted.setMessage(ahead > 0 ? "已加入队列，前面还有 " + ahead + " 个任务" : "已开始在后台执行");
        cn.bugflow.framework.auth.LoginUser actor = UserContext.get();
        queue.submit(() -> {
            if (actor != null) {
                UserContext.set(actor);
            }
            try {
                ticket.await();
                runTracked(task, bug, rework, userId, resolved);
            } catch (Exception e) {
                log.warn("后台修复未完成 taskId={} reason={}", task.getId(), e.getMessage());
            } finally {
                ticket.release();
                UserContext.clear();
            }
        });
        return accepted;
    }

    private AutoFixResult runTracked(FixTask task, Bug bug, boolean rework, Long userId,
                                     WorkspaceService.Resolved resolved) {
        Long id = task.getId();
        AiExecutor executor = executorRouter.forTask(task);
        AiStepListener listener = new AiStepListener(s -> progressService.step(id, s));
        try {
            progressService.start(id);
            executor.listen(listener);
            AutoFixResult result = startAndExecute(task, bug, rework, userId, resolved, listener, executor);
            progressService.finish(id, Boolean.TRUE.equals(result.getExecSucceeded()), result.getMessage());
            return result;
        } catch (RuntimeException e) {
            String reason = "任务未能执行：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            try {
                taskService.abandonQueued(id, reason);
            } catch (Exception ex) {
                log.error("退回未执行任务失败 taskId={}", id, ex);
            }
            progressService.finish(id, false, reason);
            throw e;
        } finally {
            executor.listen(null);
            untrack(id);
        }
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
        AiExecutor executor = executorRouter.forModule(module.getId());
        if (!executor.isEnabled()) {
            log.warn("修复中止：AI 执行器未启用 bugId={} provider={}", bugId, executor.code());
            String envTip = "orca".equals(executor.code()) ? "ORCA_ENABLED=true" : "CURSOR_ENABLED=true";
            throw new BizException(400, "AI 执行器未启用（" + executor.code()
                    + "），请在「系统管理 → AI Provider」启用该 Provider，或设置环境变量 " + envTip
                    + "；也可在项目配置中切换为已启用的 Provider");
        }
        WorkspaceService.Resolved resolved = workspaceService.resolve(userId, module.getId(), module.getLocalPath());
        // Orca 通过 ORCA_REPO / ai_provider.repo 指定 Orca 已注册的仓库，实际工作目录由 Orca worktree 动态创建，
        // 因此不强制要求项目配置本机工作副本目录；仍用该仓库标识作为串行队列锁，避免同一仓库并发写。
        String orcaRepo = "orca".equals(executor.code())
                ? aiProviderService.text(aiProviderService.config("orca"), "repo") : null;
        boolean orcaRepoMode = "orca".equals(executor.code()) && StringUtils.hasText(orcaRepo);
        if (!StringUtils.hasText(resolved.getLocalPath())) {
            if (!orcaRepoMode) {
                throw new BizException(400, "未配置本地工作副本路径，请在项目配置或「我的本机工作副本」中维护");
            }
            resolved.setLocalPath("orca:" + orcaRepo.trim());
        }
        Path workspace = Path.of(resolved.getLocalPath()).toAbsolutePath().normalize();
        if (!Files.isDirectory(workspace) && !orcaRepoMode) {
            log.warn("修复中止：本机工作副本目录不存在 bugId={} 目录={}", bugId, workspace);
            throw new BizException(400, "本机工作副本目录不存在：" + workspace
                    + "（请在当前电脑的后端环境变量 BUGFLOW_LOCAL_PATH 中配置本机目录并重启后端）");
        }
        log.info("使用工作副本 bugId={} userId={} provider={} 目录={} 来源={}",
                bugId, userId, executor.code(), workspace, resolved.isPersonal() ? "BUGFLOW_LOCAL_PATH" : "项目配置");
        return resolved;
    }

    private AutoFixResult startAndExecute(FixTask task, Bug bug, boolean rework,
                                          Long userId, WorkspaceService.Resolved resolved,
                                          AiStepListener listener, AiExecutor executor) {
        Long bugId = bug.getId();
        task = taskService.startQueued(task.getId(), executor.code() + "-executor");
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
        // Orca 自身用独立 git worktree 做隔离，不再由 BUGFLOW 切换本地工作副本分支
        boolean orcaMode = "orca".equals(executor.code());
        boolean branchCreated = false;
        ChangeSnapshotService.Capture capture = null;

        try {
            log.info("{}开始 bugId={} taskId={} Provider={} 工作副本={} 基准分支={} 是否Git仓库={}",
                    rework ? "重新修复" : "一键修复", bugId, task.getId(), executor.code(), workspace, baseBranch, isGitRepo);
            // Git 操作全部为可选增强：仅在本地工作副本确实是 Git 仓库、且执行器不自带 worktree 隔离时尝试建分支；
            // 不是 Git 仓库、无基准分支、有未提交改动或任何 Git 失败，都只记日志、绝不阻断 AI 修改本地文件。
            if (orcaMode) {
                log.info("执行器为 Orca，分支隔离交由 Orca worktree 管理 bugId={} taskId={}", bugId, task.getId());
            } else if (isGitRepo) {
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

            // 用户提示词与会话说明先落库，保证对话流里步骤紧随任务要求之后
            String chatId = task.getChatId();
            boolean resumed = StringUtils.hasText(chatId);
            saveMessage(task.getId(), "USER", buildFirstPrompt(bug, task), null, false, null, null);
            saveMessage(task.getId(), "SYSTEM", resumed
                    ? "已沿用上一轮 AI 会话，本轮在同一上下文中继续修改；可在下方继续补充条件。"
                    : "已创建 AI 对话会话，可在下方输入框继续补充修改条件。", null, false, null, null);
            // 复用上一轮会话（返工/继续修复），否则新建 AI 会话（Orca 会在此创建 worktree 并回写 task.workspace）
            if (!resumed) {
                progressService.step(task.getId(), "正在创建 AI 会话");
                chatId = executor.createChat(task, bug, workspace.toString());
            }
            if (StringUtils.hasText(chatId)) {
                task.setChatId(chatId);
                taskMapper.updateById(task);
                result.setChatId(chatId);
            }
            // Orca 可能已把 task.workspace 切换到独立 worktree，后续快照与变更统计都以此为准
            if (StringUtils.hasText(task.getWorkspace())) {
                workspace = Path.of(task.getWorkspace()).toAbsolutePath().normalize();
                result.setWorkspace(workspace.toString());
            }
            log.info("{}AI 会话 provider={} taskId={} chatId={} 续接={} 工作目录={}", resumed ? "沿用" : "已建立",
                    executor.code(), task.getId(), chatId, resumed, workspace);
            // 记录执行前后的实际文件改动（含自动重试），供「取消修改」还原
            progressService.step(task.getId(), "正在记录修改前的文件快照");
            capture = snapshotService.begin(task, workspace, true);
            progressService.step(task.getId(), "正在调用 " + executor.code());
            long started = System.currentTimeMillis();
            log.info("开始调用 AI Provider={} bugId={} taskId={} 工作副本={} 是否返工={} 会话={}（代码改动在此目录实时发生）",
                    executor.code(), bugId, task.getId(), workspace, rework, chatId);
            String output = executor.execute(task, bug, chatId);
            ExecutionReport report = parse(output);
            // 首轮可能由 CLI 直接带出 session_id（bridge 模式已预建，这里做兜底）
            String sessionId = findText(parseRoot(output), "session_id", "sessionId");
            if (!StringUtils.hasText(chatId) && StringUtils.hasText(sessionId)) {
                task.setChatId(sessionId);
                taskMapper.updateById(task);
                log.info("已回写 AI 会话 taskId={} chatId={}（来自响应）", task.getId(), sessionId);
            }
            result.setChatId(task.getChatId());

            // AI Provider 控制台可配置 autoRetryMax（默认 1 次）：
            // 失败时在同一会话里自动续轮一次，把上一轮失败原因带给 Cursor 继续修正。
            int maxRetry = aiProviderService.autoRetryMax();
            int retried = 0;
            boolean quota = !isSucceeded(report) && FixGate.isQuotaExhausted(output);
            while (!isSucceeded(report) && !quota && retried < maxRetry) {
                retried++;
                progressService.step(task.getId(), "执行未成功，开始第 " + retried + " 次自动重试");
                String reason = StringUtils.hasText(report.errorMessage)
                        ? report.errorMessage : "上一轮未产生有效的修复结果";
                String retryPrompt = String.format(
                        "上一轮自动修复未成功（原因：%s）。请基于当前本地工作区已有改动继续修正，" +
                                "严格遵守项目 Agent 说明书与禁止 Git 操作约束；" +
                                "完成后按「修改」「变更文件」「验证建议」三段用中文简明反馈。",
                        truncate(reason, 800));
                saveMessage(task.getId(), "USER", retryPrompt, null, false, null, null);
                log.info("自动续轮重试 taskId={} 第={}次 原因={}", task.getId(), retried, reason);
                output = executor.run(retryPrompt, workspace.toString(), task.getChatId());
                report = parse(output);
                quota = !isSucceeded(report) && FixGate.isQuotaExhausted(output);
                saveMessage(task.getId(), "ASSISTANT", report.testSummary, report.changedFiles,
                        isSucceeded(report), report.errorMessage, null);
            }
            long durationMs = System.currentTimeMillis() - started;
            progressService.step(task.getId(), "正在整理本轮改动");
            snapshotService.finish(capture);

            // 变更文件依次取：Cursor 输出、执行前后的实际文件差异、AI 的编辑操作、Git 状态
            String changedFiles = report.changedFiles;
            if (!StringUtils.hasText(changedFiles)) {
                List<String> actual = snapshotService.changedPaths(capture);
                List<String> found = actual != null && !actual.isEmpty() ? actual : listener.editedFiles();
                changedFiles = actual != null || !found.isEmpty()
                        ? truncate(String.join("\n", found), MAX_CONTENT_LEN)
                        : gitQuiet(workspace, "status", "--porcelain");
            }
            if (quota) {
                progressService.step(task.getId(), "AI 额度已用尽，跳过自动重试");
                result.setQuotaExhausted(true);
            }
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
            FixResult fixResult = taskService.submitExecutedResult(task.getId(), req);

            saveMessage(task.getId(), "ASSISTANT", testSummary, changedFiles, execSucceeded, errorMessage, durationMs);

            result.setResult(fixResult);
            result.setChangedFiles(changedFiles);
            result.setCommitList(commitList);
            result.setTestPassed(passed);
            result.setExecSucceeded(execSucceeded);
            result.setMessage(execSucceeded
                    ? (rework ? "重新修改执行完成，代码已更新，请人工复核后手动提交" : "自动修复执行完成，代码已修改，请人工复核测试后手动提交")
                    : quota ? errorMessage
                    : (rework ? "重新修改未产生有效结果，请人工复核" : "自动修复未产生有效结果，请人工复核"));
            log.info("{}执行完毕 bugId={} taskId={} 分支={} 耗时={}ms 执行成功={} 测试通过={} 变更文件={}",
                    rework ? "重新修复" : "一键修复", bugId, task.getId(), task.getWorkBranch(),
                    durationMs, execSucceeded, passed, changedFiles);
        } catch (Exception e) {
            // 失败时 AI 也可能已改动部分文件，需在切回分支前记录
            snapshotService.finish(capture);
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
                FixResult fixResult = taskService.submitExecutedResult(task.getId(), failed);
                result.setResult(fixResult);
            } catch (Exception submitError) {
                log.error("自动修复失败结果回写失败，taskId={}", task.getId(), submitError);
            }
            saveMessage(task.getId(), "ASSISTANT", "自动修复链路失败：" + message, null, false, message, null);
            result.setTestPassed(false);
            result.setExecSucceeded(false);
            result.setQuotaExhausted(FixGate.isQuotaExhausted(message));
            result.setMessage((rework ? "重新修复失败：" : "自动修复失败：") + message);
        } finally {
            snapshotService.finish(capture);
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
        if (!StringUtils.hasText(report.errorMessage) && !isSucceeded(report)) {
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
        if (FixGate.isQuotaExhausted(output)) {
            return "Cursor 额度已用尽，已停止自动重试：请检查 Cursor 账号订阅额度，恢复后再继续修复";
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
