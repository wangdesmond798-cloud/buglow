package cn.bugflow.task.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import cn.bugflow.framework.audit.AuditService;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.ReviewRequest;
import cn.bugflow.task.dto.ReworkRequest;
import cn.bugflow.task.dto.TaskQuery;
import cn.bugflow.task.dto.TaskCreateRequest;
import cn.bugflow.task.dto.TaskResultRequest;
import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.task.entity.FixResult;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.task.mapper.FixResultMapper;
import cn.bugflow.task.mapper.FixTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class TaskService {

    /** 仅真正占用本地工作副本的状态才算「进行中」；LOCAL_FIXED / REVIEWING 为已完成待复核，可发起新一轮修复 */
    private static final Set<String> ACTIVE = Set.of("CREATED", "ASSIGNED", "FIXING");
    /** 允许取消本轮修改的状态；复核通过的任务不在其中 */
    static final Set<String> CANCELABLE = Set.of("LOCAL_FIXED", "REVIEWING", "FAILED", "PENDING");

    /** 本机后端正在执行的任务：取消批次或超时巡检时保留，等执行结束写回结果 */
    private final Set<Long> running = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private final FixTaskMapper taskMapper;
    private final FixResultMapper resultMapper;
    private final BugMapper bugMapper;
    private final ProjectModuleMapper moduleMapper;
    private final AuditService auditService;
    private final TaskExtraStore extraStore;
    private final AiExecutorRouter executorRouter;

    /** 旧轮次的展示状态：由同一缺陷是否有更新的任务推导，不写入数据库，新一轮取消后旧轮次自动恢复 */
    static final String SUPERSEDED = "SUPERSEDED";
    private static final Set<String> OPEN_ROUND = Set.of("LOCAL_FIXED", "REVIEWING", "FAILED", "PENDING");

    /** 定期顺延本机排队和执行中任务的超时时间，避免其他后端的超时巡检把它们退回 */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60000, initialDelay = 60000)
    public void extendRunningTimeout() {
        if (running.isEmpty()) {
            return;
        }
        taskMapper.update(null, Wrappers.<FixTask>lambdaUpdate()
                .in(FixTask::getId, List.copyOf(running))
                .in(FixTask::getStatus, ACTIVE)
                .set(FixTask::getTimeoutAt, LocalDateTime.now().plusSeconds(Math.max(timeoutSeconds, 300))));
    }

    @Value("${ai.cursor.timeout-seconds:600}")
    private long timeoutSeconds;

    public void markRunning(Long taskId) {
        running.add(taskId);
    }

    public void markStopped(Long taskId) {
        running.remove(taskId);
    }

    public boolean isRunning(Long taskId) {
        return running.contains(taskId);
    }

    /** 批次/计划取消时释放仍占用本地工作副本的任务，避免后续批次误判为「进行中」；本机仍在执行的任务保留 */
    @Transactional
    public int releaseInProgress(List<Long> bugIds, Long userId) {
        if (bugIds == null || bugIds.isEmpty()) {
            return 0;
        }
        List<FixTask> tasks = taskMapper.selectList(Wrappers.<FixTask>lambdaQuery()
                .in(FixTask::getBugId, bugIds)
                .eq(userId != null, FixTask::getUserId, userId)
                .isNull(userId == null, FixTask::getUserId)
                .in(FixTask::getStatus, ACTIVE)).stream()
                .filter(t -> !isRunning(t.getId())).toList();
        for (FixTask task : tasks) {
            task.setStatus("PENDING");
            taskMapper.updateById(task);
            Bug bug = bugMapper.selectById(task.getBugId());
            if (bug != null && Set.of("CREATED", "ASSIGNED", "FIXING", "REVIEWING").contains(bug.getFixStatus())) {
                bug.setFixStatus("PENDING");
                bugMapper.updateById(bug);
            }
        }
        return tasks.size();
    }

    @Transactional
    public FixTask create(TaskCreateRequest req) {
        FixTask existed = taskMapper.selectOne(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getIdempotencyKey, req.getIdempotencyKey())
                .last("limit 1"));
        if (existed != null) {
            return existed;
        }
        Bug bug = bugMapper.selectById(req.getBugId());
        if (bug == null) {
            throw new BizException(404, "缺陷不存在");
        }
        FixGate.check(bug);
        Long userId = req.getUserId() != null ? req.getUserId()
                : (UserContext.get() == null ? null : UserContext.get().getId());
        Long active = taskMapper.selectCount(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getBugId, req.getBugId())
                .eq(userId != null, FixTask::getUserId, userId)
                .isNull(userId == null, FixTask::getUserId)
                .in(FixTask::getStatus, ACTIVE));
        if (active != null && active > 0) {
            throw new BizException(409, "该缺陷已有进行中的任务，请先取消或关闭");
        }

        // 代码仓库属于项目级配置，建任务时从缺陷所属项目读取，不接受前端传值
        ProjectModule module = moduleMapper.selectById(bug.getModuleId());
        String repo = module == null ? null : module.getRepo();
        String baseBranch = module == null || module.getDefaultBranch() == null || module.getDefaultBranch().isBlank()
                ? "main" : module.getDefaultBranch();
        String workspace = module == null ? null : module.getLocalPath();

        // 工作分支编号优先用禅道 bugId，与缺陷清单编号一致
        Long branchBugId = bug.getSourceBugId() != null ? bug.getSourceBugId() : bug.getId();
        FixTask task = new FixTask();
        task.setUserId(userId);
        task.setBugId(req.getBugId());
        task.setSourceBugId(bug.getSourceBugId());
        task.setIdempotencyKey(req.getIdempotencyKey());
        task.setRepo(repo);
        task.setWorkspace(workspace);
        task.setBaseBranch(baseBranch);
        task.setWorkBranch("fix/bug-" + branchBugId + "-" + System.currentTimeMillis());
        task.setAiProvider(executorRouter.defaultCode(bug.getModuleId()));
        task.setStatus("CREATED");
        task.setAcceptance(req.getAcceptance() == null ? "" : String.join("; ", req.getAcceptance()));
        task.setTimeoutAt(LocalDateTime.now().plusSeconds(timeoutSeconds));
        taskMapper.insert(task);
        auditService.record("system", "TASK_CREATE", "FIX_TASK", task.getId(), req.getIdempotencyKey());
        return task;
    }

    @Transactional
    public FixTask assign(Long taskId, String actor) {
        FixTask task = requireTask(taskId);
        if (!"CREATED".equals(task.getStatus())) {
            throw new BizException(409, "只有 CREATED 状态的任务可以指派");
        }
        task.setStatus("ASSIGNED");
        task.setAssignee(actor);
        taskMapper.updateById(task);
        auditService.record(actor, "TASK_ASSIGN", "FIX_TASK", taskId, null);
        return task;
    }

    @Transactional
    public FixTask claimNext(String executor) {
        FixTask task = taskMapper.selectOne(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getStatus, "ASSIGNED")
                .orderByAsc(FixTask::getCreatedAt)
                .last("limit 1"));
        if (task == null) {
            return null;
        }
        task.setStatus("FIXING");
        task.setAssignee(executor);
        taskMapper.updateById(task);
        Bug bug = bugMapper.selectById(task.getBugId());
        if (bug != null) {
            bug.setFixStatus("FIXING");
            bugMapper.updateById(bug);
            task.setSourceBugId(bug.getSourceBugId());
        }
        auditService.record(executor, "TASK_CLAIM", "FIX_TASK", task.getId(), null);
        return task;
    }

    /** 自动修复链路：把已指派任务直接置为修复中，避免取到全局其他任务 */
    @Transactional
    public FixTask markFixing(Long taskId, String executor) {
        FixTask task = requireTask(taskId);
        if (!"ASSIGNED".equals(task.getStatus())) {
            throw new BizException(409, "只有已指派状态的任务可以开始修复");
        }
        task.setStatus("FIXING");
        task.setAssignee(executor);
        taskMapper.updateById(task);
        Bug bug = bugMapper.selectById(task.getBugId());
        if (bug != null) {
            bug.setFixStatus("FIXING");
            bugMapper.updateById(bug);
        }
        auditService.record(executor, "TASK_CLAIM", "FIX_TASK", taskId, null);
        return task;
    }

    /** 排队结束、开始执行。排队期间被退回且没有更新轮次的任务可以继续 */
    @Transactional
    public FixTask startQueued(Long taskId, String executor) {
        FixTask task = requireTask(taskId);
        boolean released = "PENDING".equals(task.getStatus()) && resultOf(taskId) == null && newerRound(task) == null;
        if (!"CREATED".equals(task.getStatus()) && !released) {
            throw new BizException(409, "任务在排队期间已被取消或替代");
        }
        Bug bug = bugMapper.selectById(task.getBugId());
        FixGate.check(bug);
        task.setStatus("FIXING");
        task.setAssignee(executor);
        task.setTimeoutAt(LocalDateTime.now().plusSeconds(timeoutSeconds));
        taskMapper.updateById(task);
        if (bug != null) {
            bug.setFixStatus("FIXING");
            bugMapper.updateById(bug);
        }
        auditService.record(executor, "TASK_CLAIM", "FIX_TASK", taskId, null);
        return task;
    }

    /** 未能开始执行的任务退回待处理 */
    @Transactional
    public void abandonQueued(Long taskId, String reason) {
        FixTask task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        int updated = taskMapper.update(null, Wrappers.<FixTask>lambdaUpdate()
                .eq(FixTask::getId, taskId)
                .in(FixTask::getStatus, ACTIVE)
                .set(FixTask::getStatus, "PENDING"));
        if (updated > 0) {
            resetBug(task, "PENDING");
        }
        extraStore.record(taskId, "SYSTEM", reason);
    }

    /** 回收因本机后端退出而中断的任务 */
    @Transactional
    public void recoverInterrupted(Long taskId, String key) {
        FixTask task = taskMapper.selectById(taskId);
        if (task == null || !java.util.Objects.equals(task.getIdempotencyKey(), key) || isRunning(taskId)) {
            return;
        }
        boolean released = "PENDING".equals(task.getStatus());
        if ((!ACTIVE.contains(task.getStatus()) && !released) || resultOf(taskId) != null) {
            return;
        }
        boolean started = "FIXING".equals(task.getStatus()) || released;
        String message = started
                ? "本机后端退出，执行中断。工作副本中可能留有部分改动，请检查后继续修复"
                : "本机后端退出，任务尚未开始执行";
        int updated = taskMapper.update(null, Wrappers.<FixTask>lambdaUpdate()
                .eq(FixTask::getId, taskId)
                .eq(FixTask::getStatus, task.getStatus())
                .set(FixTask::getStatus, "FAILED"));
        if (updated == 0) {
            return;
        }
        FixResult result = new FixResult();
        result.setTaskId(taskId);
        result.setIdempotencyKey("interrupted-" + taskId);
        result.setTestSummary(message);
        result.setTestPassed(0);
        result.setErrorMessage(message);
        resultMapper.insert(result);
        if (newerRound(task) == null) {
            resetBug(task, "FAILED");
        }
        extraStore.record(taskId, "SYSTEM", message);
        auditService.record("system", "TASK_INTERRUPTED", "FIX_TASK", taskId, message);
    }

    /** 只改写仍处于进行中的缺陷状态，保留用户手动标记的结果 */
    private void resetBug(FixTask task, String status) {
        bugMapper.update(null, Wrappers.<Bug>lambdaUpdate()
                .eq(Bug::getId, task.getBugId())
                .in(Bug::getFixStatus, List.of("CREATED", "ASSIGNED", "FIXING"))
                .set(Bug::getFixStatus, status));
    }

    /** 同一账号、同一缺陷下最新的有效轮次（比当前任务新时才返回） */
    private FixTask newerRound(FixTask task) {
        return taskMapper.selectOne(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getBugId, task.getBugId())
                .eq(task.getUserId() != null, FixTask::getUserId, task.getUserId())
                .isNull(task.getUserId() == null, FixTask::getUserId)
                .gt(FixTask::getId, task.getId())
                .ne(FixTask::getStatus, "CANCELLED")
                .orderByDesc(FixTask::getId)
                .last("limit 1"));
    }

    private void requireLatest(FixTask task) {
        FixTask newer = newerRound(task);
        if (newer != null) {
            throw new BizException(409, "该任务已被新一轮任务 #" + newer.getId() + " 替代，请在最新一轮上操作");
        }
    }

    /** 要求任务属于当前登录账号 */
    public FixTask requireOwned(Long taskId) {
        FixTask task = requireTask(taskId);
        if (!java.util.Objects.equals(task.getUserId(), currentUserId())) {
            throw new BizException(404, "任务不存在或不属于当前账号");
        }
        return task;
    }

    /** 重新打开已修复或已解决的缺陷，使其可以再次修复 */
    @Transactional
    public void reopenBug(Long bugId) {
        Bug bug = bugMapper.selectById(bugId);
        if (bug == null) {
            throw new BizException(404, "缺陷不存在");
        }
        if (!FixGate.isDone(bug)) {
            throw new BizException(409, "只有已修复或已解决的缺陷可以重新打开");
        }
        bugMapper.update(null, Wrappers.<Bug>lambdaUpdate()
                .eq(Bug::getId, bugId)
                .eq(Bug::getFixStatus, bug.getFixStatus())
                .set(Bug::getFixStatus, "PENDING"));
        cn.bugflow.framework.auth.LoginUser me = UserContext.get();
        auditService.record(me == null ? "user" : me.getUsername(), "BUG_REOPEN", "BUG", bugId, "原状态=" + bug.getFixStatus());
    }

    @Transactional
    public FixResult submitResult(Long taskId, TaskResultRequest req) {
        return saveResult(taskId, req, false);
    }

    /**
     * 本机自动修复链路写回结果。执行期间任务可能被取消批次或超时巡检（含其他后端发起）退回 PENDING，
     * 此时 AI 已经改过代码，仍需保存结果。
     */
    @Transactional
    public FixResult submitExecutedResult(Long taskId, TaskResultRequest req) {
        return saveResult(taskId, req, true);
    }

    private FixResult saveResult(Long taskId, TaskResultRequest req, boolean executed) {
        FixResult existed = resultMapper.selectOne(Wrappers.<FixResult>lambdaQuery()
                .eq(FixResult::getIdempotencyKey, req.getIdempotencyKey())
                .last("limit 1"));
        if (existed != null) {
            return existed;
        }
        FixTask task = requireTask(taskId);
        boolean released = executed && "PENDING".equals(task.getStatus()) && resultOf(taskId) == null;
        if (!"FIXING".equals(task.getStatus()) && !released) {
            throw new BizException(409, "任务不在修复中状态，拒绝回传");
        }

        FixResult result = new FixResult();
        result.setTaskId(taskId);
        result.setIdempotencyKey(req.getIdempotencyKey());
        result.setCommitList(req.getCommitList());
        result.setChangedFiles(req.getChangedFiles());
        result.setTestSummary(req.getTestSummary());
        result.setTestPassed(Boolean.TRUE.equals(req.getTestPassed()) ? 1 : 0);
        result.setDurationMs(req.getDurationMs());
        result.setErrorMessage(req.getErrorMessage());
        resultMapper.insert(result);

        // AI 执行成功（代码已在本地工作副本修改）即进入本地已修复；只有明确失败才置 FAILED。
        // 测试是否真正通过由人工复核决定，不因 Cursor 未跑测试而误判为失败。
        boolean succeeded = Boolean.TRUE.equals(req.getExecSucceeded())
                || Boolean.TRUE.equals(req.getTestPassed());
        task.setStatus(succeeded ? "LOCAL_FIXED" : "FAILED");
        taskMapper.updateById(task);
        Bug bug = bugMapper.selectById(task.getBugId());
        // 被退回后若同一缺陷已有更新的任务，缺陷状态以新任务为准
        boolean superseded = released && taskMapper.selectCount(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getBugId, task.getBugId())
                .gt(FixTask::getId, task.getId())) > 0;
        if (bug != null && !superseded) {
            bug.setFixStatus(succeeded ? "LOCAL_FIXED" : "FAILED");
            bugMapper.updateById(bug);
        }
        auditService.record("executor", "TASK_RESULT", "FIX_TASK", taskId, req.getTestSummary());
        return result;
    }

    /** 缺陷标记为「本地 AI 已解决」时，同步关闭当前账号处于本地已修复的任务（仅本地，不回写禅道） */
    @Transactional
    public void markLocalAiResolvedByBug(Long bugId) {
        Long userId = UserContext.get() == null ? null : UserContext.get().getId();
        List<FixTask> tasks = taskMapper.selectList(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getBugId, bugId)
                .in(FixTask::getStatus, List.of("LOCAL_FIXED", "REVIEWING"))
                .and(w -> {
                    if (userId == null) {
                        w.isNull(FixTask::getUserId);
                    } else {
                        w.eq(FixTask::getUserId, userId).or().isNull(FixTask::getUserId);
                    }
                }));
        for (FixTask task : tasks) {
            task.setStatus("FIXED");
            taskMapper.updateById(task);
            auditService.record("user", "TASK_LOCAL_AI_RESOLVED", "FIX_TASK", task.getId(), "本地 AI 已解决");
        }
    }

    /** 校验任务可由当前账号复核 */
    public FixTask requireReviewable(Long taskId) {
        FixTask task = requireOwned(taskId);
        if (!Set.of("REVIEWING", "LOCAL_FIXED").contains(task.getStatus())) {
            throw new BizException(409, "只有本地已修复（待复核）状态的任务可以复核");
        }
        requireLatest(task);
        return task;
    }

    @Transactional
    public FixTask review(Long taskId, ReviewRequest req) {
        return review(taskId, req, Boolean.TRUE.equals(req.getApproved()) ? "APPROVE" : "REJECT", req.getComment());
    }

    @Transactional
    public FixTask review(Long taskId, ReviewRequest req, String kind, String note) {
        FixTask task = requireReviewable(taskId);
        boolean approved = Boolean.TRUE.equals(req.getApproved());
        task.setStatus(approved ? "FIXED" : "PENDING");
        extraStore.record(taskId, kind, note);
        taskMapper.updateById(task);
        Bug bug = bugMapper.selectById(task.getBugId());
        if (bug != null) {
            bug.setFixStatus(approved ? "FIXED" : "PENDING");
            bugMapper.updateById(bug);
        }
        auditService.record("reviewer", approved ? "TASK_APPROVE" : "TASK_REJECT", "FIX_TASK", taskId, req.getComment());
        return task;
    }

    /** 校验任务可由当前账号取消修改 */
    public FixTask requireCancelable(Long taskId) {
        FixTask task = requireTask(taskId);
        if (!java.util.Objects.equals(task.getUserId(), currentUserId())) {
            throw new BizException(404, "任务不存在或不属于当前账号");
        }
        if (!CANCELABLE.contains(task.getStatus())) {
            throw new BizException(409, "只有本地已修复、失败或待处理状态的任务可以取消修改");
        }
        return task;
    }

    /** 文件还原后把任务标为已取消，并按同一缺陷剩余的最新任务重算缺陷状态 */
    @Transactional
    public FixTask markChangesCancelled(Long taskId, String detail) {
        FixTask task = requireCancelable(taskId);
        int updated = taskMapper.update(null, Wrappers.<FixTask>lambdaUpdate()
                .eq(FixTask::getId, taskId)
                .in(FixTask::getStatus, CANCELABLE)
                .set(FixTask::getStatus, "CANCELLED"));
        if (updated == 0) {
            throw new BizException(409, "任务状态已变化，请刷新后重试");
        }
        task.setStatus("CANCELLED");
        Bug bug = bugMapper.selectById(task.getBugId());
        if (bug != null && bug.getFixStatus() != null && CANCELABLE.contains(bug.getFixStatus())) {
            FixTask latest = taskMapper.selectOne(Wrappers.<FixTask>lambdaQuery()
                    .eq(FixTask::getBugId, task.getBugId())
                    .eq(task.getUserId() != null, FixTask::getUserId, task.getUserId())
                    .isNull(task.getUserId() == null, FixTask::getUserId)
                    .ne(FixTask::getStatus, "CANCELLED")
                    .orderByDesc(FixTask::getId)
                    .last("limit 1"));
            String next = "PENDING";
            if (latest != null && Set.of("LOCAL_FIXED", "REVIEWING", "FIXING").contains(latest.getStatus())) {
                next = latest.getStatus();
            }
            bug.setFixStatus(next);
            bugMapper.updateById(bug);
        }
        auditService.record("reviewer", "TASK_CANCEL_CHANGES", "FIX_TASK", taskId, detail);
        return task;
    }

    /** 人工复核不通过或执行失败后，基于原任务创建返工任务。历史任务保留，不覆盖原结果。 */
    @Transactional
    public FixTask rework(Long taskId, ReworkRequest req) {
        FixTask previous = requireOwned(taskId);
        if (!Set.of("REVIEWING", "LOCAL_FIXED", "FAILED", "PENDING").contains(previous.getStatus())) {
            throw new BizException(409, "只有本地已修复、失败或待处理状态的任务可以重新修改");
        }
        FixGate.check(bugMapper.selectById(previous.getBugId()));
        Long ownerId = previous.getUserId() != null ? previous.getUserId()
                : (UserContext.get() == null ? null : UserContext.get().getId());
        Long active = taskMapper.selectCount(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getBugId, previous.getBugId())
                .eq(ownerId != null, FixTask::getUserId, ownerId)
                .isNull(ownerId == null, FixTask::getUserId)
                .in(FixTask::getStatus, ACTIVE)
                .ne(FixTask::getId, previous.getId()));
        if (active != null && active > 0) {
            throw new BizException(409, "该缺陷已有其他进行中的任务，请先关闭后再重新修改");
        }
        requireLatest(previous);

        String reason = req == null || !StringUtils.hasText(req.getComment())
                ? "人工复核未通过，需根据复核意见重新修改"
                : req.getComment().trim();
        List<String> acceptance = new ArrayList<>();
        if (req != null && req.getAcceptance() != null) {
            for (String item : req.getAcceptance()) {
                if (StringUtils.hasText(item)) {
                    acceptance.add(item.trim());
                }
            }
        }
        if (acceptance.isEmpty() && StringUtils.hasText(previous.getAcceptance())) {
            // 只继承用户填写的验收标准，不累积历次返工说明
            for (String item : ReviewPackageBuilder.userAcceptance(previous.getAcceptance()).split("[;\\n]")) {
                if (StringUtils.hasText(item)) {
                    acceptance.add(item.trim());
                }
            }
        }
        acceptance.add("返工任务：上一轮任务 #" + previous.getId());
        acceptance.add("返工原因：" + reason);

        if ("REVIEWING".equals(previous.getStatus()) || "LOCAL_FIXED".equals(previous.getStatus())
                || "PENDING".equals(previous.getStatus())) {
            previous.setStatus("PENDING");
            taskMapper.updateById(previous);
            Bug bug = bugMapper.selectById(previous.getBugId());
            if (bug != null) {
                bug.setFixStatus("PENDING");
                bugMapper.updateById(bug);
            }
        }
        auditService.record("reviewer", "TASK_REJECT", "FIX_TASK", previous.getId(), reason);
        extraStore.record(previous.getId(), "REWORK", reason);

        FixTask task = create(new TaskCreateRequest() {{
            setBugId(previous.getBugId());
            setUserId(ownerId);
            setIdempotencyKey("rework-" + previous.getId() + "-" + System.currentTimeMillis());
            setAcceptance(acceptance);
        }});
        // 返工任务沿用上一轮 Provider，避免项目切换默认 AI 后 Orca 会话被 Cursor 接管（或反之）
        if (StringUtils.hasText(previous.getAiProvider())
                && !previous.getAiProvider().equals(task.getAiProvider())) {
            task.setAiProvider(previous.getAiProvider());
            taskMapper.updateById(task);
        }
        auditService.record("reviewer", "TASK_REWORK", "FIX_TASK", task.getId(),
                "reworkOf=" + previous.getId() + "; " + reason);
        return task;
    }

    public List<FixTask> list(TaskQuery q) {
        TaskQuery query = q == null ? new TaskQuery() : q;
        Long keywordAsId = parseLong(query.getKeyword());
        List<Long> bugIdsBySource = keywordAsId == null ? List.of() : bugMapper.selectList(
                Wrappers.<Bug>lambdaQuery().eq(Bug::getSourceBugId, keywordAsId)
                        .select(Bug::getId)).stream().map(Bug::getId).toList();
        boolean byKeyword = StringUtils.hasText(query.getKeyword());
        List<Long> bugIdsByTitle = !byKeyword ? List.of() : bugMapper.selectList(
                Wrappers.<Bug>lambdaQuery().like(Bug::getTitle, query.getKeyword().trim())
                        .inSql(Bug::getId, "SELECT bug_id FROM fix_task WHERE user_id "
                                + (currentUserId() == null ? "IS NULL" : "= " + currentUserId()))
                        .select(Bug::getId)).stream().map(Bug::getId).toList();
        String status = StringUtils.hasText(query.getStatus()) ? query.getStatus() : null;
        List<FixTask> tasks = taskMapper.selectList(Wrappers.<FixTask>lambdaQuery()
                .in(SUPERSEDED.equals(status), FixTask::getStatus, OPEN_ROUND)
                .eq(status != null && !SUPERSEDED.equals(status), FixTask::getStatus, status)
                .like(query.getAssignee() != null && !query.getAssignee().isBlank(), FixTask::getAssignee, query.getAssignee())
                .like(query.getRepo() != null && !query.getRepo().isBlank(), FixTask::getRepo, query.getRepo())
                .and(query.getKeyword() != null && !query.getKeyword().isBlank(),
                        w -> {
                            w.like(FixTask::getRepo, query.getKeyword())
                                    .or().like(FixTask::getWorkBranch, query.getKeyword())
                                    .or().like(FixTask::getAcceptance, query.getKeyword())
                                    .or().like(FixTask::getAssignee, query.getKeyword())
                                    .or().like(FixTask::getStatus, query.getKeyword())
                                    .or().like(FixTask::getBaseBranch, query.getKeyword());
                            if (!bugIdsByTitle.isEmpty()) {
                                w.or().in(FixTask::getBugId, bugIdsByTitle);
                            }
                            if (keywordAsId != null) {
                                w.or().eq(FixTask::getBugId, keywordAsId);
                                if (!bugIdsBySource.isEmpty()) {
                                    w.or().in(FixTask::getBugId, bugIdsBySource);
                                }
                            }
                        })
                .ge(query.getCreatedDateFrom() != null && !query.getCreatedDateFrom().isBlank(),
                        FixTask::getCreatedAt, query.getCreatedDateFrom() != null && !query.getCreatedDateFrom().isBlank()
                                ? LocalDate.parse(query.getCreatedDateFrom()).atStartOfDay() : null)
                .le(query.getCreatedDateTo() != null && !query.getCreatedDateTo().isBlank(),
                        FixTask::getCreatedAt, query.getCreatedDateTo() != null && !query.getCreatedDateTo().isBlank()
                                ? LocalDate.parse(query.getCreatedDateTo()).atTime(LocalTime.MAX) : null)
                .eq(currentUserId() != null, FixTask::getUserId, currentUserId())
                .isNull(currentUserId() == null, FixTask::getUserId)
                .orderByDesc(FixTask::getId));
        fillSourceBugId(tasks);
        if (status != null) {
            tasks = tasks.stream().filter(t -> status.equals(t.getStatus())).toList();
        }
        return groupByBug(tasks);
    }

    /** 同一缺陷的任务排在一起：组间按最新任务倒序，组内按轮次倒序 */
    static List<FixTask> groupByBug(List<FixTask> tasks) {
        java.util.Map<Long, List<FixTask>> groups = new java.util.LinkedHashMap<>();
        tasks.stream().sorted(java.util.Comparator.comparing(FixTask::getId).reversed())
                .forEach(t -> groups.computeIfAbsent(t.getBugId(), k -> new ArrayList<>()).add(t));
        return groups.values().stream().flatMap(List::stream).collect(java.util.stream.Collectors.toList());
    }

    public FixTask get(Long id) {
        FixTask task = requireTask(id);
        fillSourceBugId(List.of(task));
        return task;
    }

    private Long currentUserId() {
        return UserContext.get() == null ? null : UserContext.get().getId();
    }

    public List<FixTask> byBug(Long bugId) {
        List<FixTask> tasks = taskMapper.selectList(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getBugId, bugId)
                .eq(currentUserId() != null, FixTask::getUserId, currentUserId())
                .isNull(currentUserId() == null, FixTask::getUserId)
                .orderByDesc(FixTask::getId));
        fillSourceBugId(tasks);
        return tasks;
    }

    public FixResult resultOf(Long taskId) {
        return resultMapper.selectOne(Wrappers.<FixResult>lambdaQuery()
                .eq(FixResult::getTaskId, taskId)
                .orderByDesc(FixResult::getId)
                .last("limit 1"));
    }

    /** 批量填充禅道 bugId，供列表/详情展示 */
    private void fillSourceBugId(List<FixTask> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return;
        }
        List<Long> bugIds = tasks.stream()
                .map(FixTask::getBugId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (bugIds.isEmpty()) {
            return;
        }
        java.util.Map<Long, Bug> bugs = bugMapper.selectList(Wrappers.<Bug>lambdaQuery()
                        .select(Bug::getId, Bug::getSourceBugId, Bug::getTitle, Bug::getFixStatus)
                        .in(Bug::getId, bugIds)).stream()
                .collect(java.util.stream.Collectors.toMap(Bug::getId, b -> b, (a, b) -> a));
        Long owner = tasks.get(0).getUserId();
        // 轮次按完整任务链计算，不受筛选条件影响
        java.util.Map<Long, List<FixTask>> chains = taskMapper.selectList(Wrappers.<FixTask>lambdaQuery()
                        .select(FixTask::getId, FixTask::getBugId, FixTask::getStatus)
                        .in(FixTask::getBugId, bugIds)
                        .eq(owner != null, FixTask::getUserId, owner)
                        .isNull(owner == null, FixTask::getUserId)
                        .orderByAsc(FixTask::getId)).stream()
                .collect(java.util.stream.Collectors.groupingBy(FixTask::getBugId));
        for (FixTask t : tasks) {
            Bug bug = bugs.get(t.getBugId());
            if (bug != null) {
                t.setSourceBugId(bug.getSourceBugId());
                t.setBugTitle(bug.getTitle());
                t.setBugFixStatus(bug.getFixStatus());
            }
            applyChain(t, chains.getOrDefault(t.getBugId(), List.of(t)));
        }
    }

    /** chain 为同一缺陷的全部任务，按 ID 升序 */
    static void applyChain(FixTask t, List<FixTask> chain) {
        Long latest = null;
        for (int i = 0; i < chain.size(); i++) {
            FixTask c = chain.get(i);
            if (c.getId().equals(t.getId())) {
                t.setRound(i + 1);
            }
            if (!"CANCELLED".equals(c.getStatus())) {
                latest = c.getId();
            }
        }
        t.setTotalRounds(chain.size());
        if (latest != null && latest > t.getId() && OPEN_ROUND.contains(t.getStatus())) {
            t.setStatus(SUPERSEDED);
            t.setSupersededBy(latest);
        }
    }

    private static Long parseLong(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || !trimmed.chars().allMatch(Character::isDigit)) {
            return null;
        }
        try {
            return Long.valueOf(trimmed);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private FixTask requireTask(Long id) {
        FixTask task = taskMapper.selectById(id);
        if (task == null) {
            throw new BizException(404, "任务不存在");
        }
        Long me = currentUserId();
        if (task.getUserId() != null && me != null && !task.getUserId().equals(me)) {
            throw new BizException(404, "任务不存在或不属于当前账号");
        }
        return task;
    }
}
