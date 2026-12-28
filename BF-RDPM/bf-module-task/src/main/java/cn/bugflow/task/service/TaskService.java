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

    private final FixTaskMapper taskMapper;
    private final FixResultMapper resultMapper;
    private final BugMapper bugMapper;
    private final ProjectModuleMapper moduleMapper;
    private final AuditService auditService;

    @Value("${ai.cursor.timeout-seconds:600}")
    private long timeoutSeconds;

    /** 批次/计划取消时释放仍占用本地工作副本的任务，避免后续批次误判为「进行中」 */
    @Transactional
    public int releaseInProgress(List<Long> bugIds, Long userId) {
        if (bugIds == null || bugIds.isEmpty()) {
            return 0;
        }
        List<FixTask> tasks = taskMapper.selectList(Wrappers.<FixTask>lambdaQuery()
                .in(FixTask::getBugId, bugIds)
                .eq(userId != null, FixTask::getUserId, userId)
                .isNull(userId == null, FixTask::getUserId)
                .in(FixTask::getStatus, ACTIVE));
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

    @Transactional
    public FixResult submitResult(Long taskId, TaskResultRequest req) {
        FixResult existed = resultMapper.selectOne(Wrappers.<FixResult>lambdaQuery()
                .eq(FixResult::getIdempotencyKey, req.getIdempotencyKey())
                .last("limit 1"));
        if (existed != null) {
            return existed;
        }
        FixTask task = requireTask(taskId);
        if (!"FIXING".equals(task.getStatus())) {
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
        if (bug != null) {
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

    @Transactional
    public FixTask review(Long taskId, ReviewRequest req) {
        FixTask task = requireTask(taskId);
        if (!Set.of("REVIEWING", "LOCAL_FIXED").contains(task.getStatus())) {
            throw new BizException(409, "只有本地已修复（待复核）状态的任务可以复核");
        }
        boolean approved = Boolean.TRUE.equals(req.getApproved());
        task.setStatus(approved ? "FIXED" : "PENDING");
        taskMapper.updateById(task);
        Bug bug = bugMapper.selectById(task.getBugId());
        if (bug != null) {
            bug.setFixStatus(approved ? "FIXED" : "PENDING");
            bugMapper.updateById(bug);
        }
        auditService.record("reviewer", approved ? "TASK_APPROVE" : "TASK_REJECT", "FIX_TASK", taskId, req.getComment());
        return task;
    }

    /** 人工复核不通过或执行失败后，基于原任务创建返工任务。历史任务保留，不覆盖原结果。 */
    @Transactional
    public FixTask rework(Long taskId, ReworkRequest req) {
        FixTask previous = requireTask(taskId);
        if (!Set.of("REVIEWING", "LOCAL_FIXED", "FAILED", "PENDING").contains(previous.getStatus())) {
            throw new BizException(409, "只有本地已修复、失败或待处理状态的任务可以重新修改");
        }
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
            for (String item : previous.getAcceptance().split("[;\\n]")) {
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

        FixTask task = create(new TaskCreateRequest() {{
            setBugId(previous.getBugId());
            setUserId(ownerId);
            setIdempotencyKey("rework-" + previous.getId() + "-" + System.currentTimeMillis());
            setAcceptance(acceptance);
        }});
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
        List<FixTask> tasks = taskMapper.selectList(Wrappers.<FixTask>lambdaQuery()
                .eq(query.getStatus() != null && !query.getStatus().isBlank(), FixTask::getStatus, query.getStatus())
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
                .orderByDesc(FixTask::getCreatedAt));
        fillSourceBugId(tasks);
        return tasks;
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
                .orderByDesc(FixTask::getCreatedAt));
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
        java.util.Map<Long, Long> sourceByBugId = bugMapper.selectBatchIds(bugIds).stream()
                .filter(b -> b.getSourceBugId() != null)
                .collect(java.util.stream.Collectors.toMap(Bug::getId, Bug::getSourceBugId, (a, b) -> a));
        tasks.forEach(t -> t.setSourceBugId(sourceByBugId.get(t.getBugId())));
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
