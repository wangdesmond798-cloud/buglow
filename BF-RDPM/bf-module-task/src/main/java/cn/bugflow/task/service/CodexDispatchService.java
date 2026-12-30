package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.AutoFixResult;
import cn.bugflow.task.dto.CodexDispatchRequest;
import cn.bugflow.task.dto.CodexDispatchResult;
import cn.bugflow.task.entity.CodexDispatchItem;
import cn.bugflow.task.entity.CodexDispatchPlan;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.CodexDispatchItemMapper;
import cn.bugflow.task.mapper.CodexDispatchPlanMapper;
import cn.bugflow.task.mapper.FixTaskMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * Orca 统筹分批派单服务。
 * - Codex 决策者（只读）按模块/标题决定分批顺序与理由；
 * - 派单计划由单线程队列串行驱动每条缺陷进入 Orca 统筹链路（隔离工作树 + 动态选定执行 Agent），
 *   同一时刻只修一个缺陷，避免并发写冲突；
 * - 支持手动按钮与定时任务两种触发，以及仅生成计划不立即执行。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CodexDispatchService {

    /** 仅真正占用本地工作副本的状态才算「进行中」；LOCAL_FIXED 是已完成的本地修复终态，不阻塞再次派单 */
    private static final Set<String> ACTIVE_TASK_STATUS = Set.of("CREATED", "ASSIGNED", "FIXING");
    private static final Set<String> DONE_BUG_STATUS = Set.of("FIXED", "IGNORED", "AI_RESOLVED", "RESOLVED");
    private static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 单线程串行执行器：全系统同一时刻只有一个派单计划在驱动 Orca 统筹修复 */
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bugflow-codex-dispatch");
        t.setDaemon(true);
        return t;
    });
    private final Set<Long> cancelled = ConcurrentHashMap.newKeySet();

    private final CodexDispatchPlanMapper planMapper;
    private final CodexDispatchItemMapper itemMapper;
    private final BugMapper bugMapper;
    private final ProjectModuleMapper moduleMapper;
    private final FixTaskMapper taskMapper;
    private final CodexDispatchExecutor codexDispatchExecutor;
    private final AutoFixService autoFixService;
    private final TaskService taskService;
    private final AiExecutorRouter executorRouter;
    private final WorkspaceService workspaceService;
    private final RunJournal journal;

    private void submitPlan(Long planId, String key, String acceptance, Long userId) {
        journal.add(RunJournal.PLAN, planId, key);
        executor.submit(() -> {
            try {
                runPlan(planId, acceptance, userId);
                journal.remove(RunJournal.PLAN, planId);
            } catch (Exception e) {
                log.error("派单计划异常中止 planId={}", planId, e);
            }
        });
    }

    private static String journalKey(CodexDispatchPlan plan) {
        return plan.getUserId() + ":" + plan.getName();
    }

    /** 回收因本机后端退出而中断的派单计划；未执行项保留，可手动继续 */
    public void recoverInterrupted(Long planId, String key) {
        CodexDispatchPlan plan = planMapper.selectById(planId);
        if (plan == null || !journalKey(plan).equals(key) || !"RUNNING".equals(plan.getStatus())) {
            return;
        }
        itemMapper.update(null, Wrappers.<CodexDispatchItem>lambdaUpdate()
                .eq(CodexDispatchItem::getPlanId, planId)
                .eq(CodexDispatchItem::getStatus, "RUNNING")
                .set(CodexDispatchItem::getStatus, "FAILED")
                .set(CodexDispatchItem::getMessage, "本机后端退出，执行中断")
                .set(CodexDispatchItem::getFinishedAt, LocalDateTime.now()));
        finishPlan(planId);
    }

    /** 创建派单计划；autoExecute=true 时后台串行交给 Orca 统筹执行 */
    @Transactional
    public CodexDispatchResult create(CodexDispatchRequest req) {
        CodexDispatchRequest request = req == null ? new CodexDispatchRequest() : req;
        Long userId = request.getUserId() != null ? request.getUserId()
                : (UserContext.get() == null ? null : UserContext.get().getId());
        if (!executorRouter.anyEnabled()) {
            throw new BizException(400, "AI 执行器未启用，请在「系统管理 → AI Provider」启用 cursor 或 orca");
        }
        boolean autoExecute = request.getAutoExecute() == null || request.getAutoExecute();
        String acceptance = StringUtils.hasText(request.getAcceptance()) ? request.getAcceptance().trim() : "";

        String titleKeywords = StringUtils.hasText(request.getTitleKeywords()) ? request.getTitleKeywords().trim() : "";
        int titleLevel = request.getTitleLevel() == null ? 0 : Math.max(0, Math.min(3, request.getTitleLevel()));
        boolean groupByTitle = Boolean.TRUE.equals(request.getGroupByTitle())
                || StringUtils.hasText(titleKeywords) || request.getTitleLevel() != null;

        List<Bug> candidates = findDispatchableBugs(request.getModuleIds(), titleKeywords);
        if (candidates.isEmpty()) {
            throw new BizException(400, "当前没有匹配的待修复缺陷（需已配置本地工作副本、无进行中修复任务，且标题符合筛选条件）");
        }
        Map<Long, ProjectModule> modules = moduleMapper.selectList(null).stream()
                .collect(Collectors.toMap(ProjectModule::getId, m -> m, (a, b) -> a, HashMap::new));
        CodexDispatchExecutor.DispatchPlan dispatchPlan = codexDispatchExecutor.plan(
                candidates, modules, acceptance, groupByTitle, titleLevel);
        if (dispatchPlan.getBatches().isEmpty()) {
            throw new BizException(400, "Codex 未生成有效的分批计划");
        }

        String triggerType = StringUtils.hasText(request.getTriggerType()) ? request.getTriggerType().trim() : "MANUAL";
        CodexDispatchPlan plan = new CodexDispatchPlan();
        plan.setName(StringUtils.hasText(request.getName()) ? request.getName().trim()
                : "Codex 派单 " + LocalDateTime.now().format(NAME_TIME));
        plan.setUserId(userId);
        plan.setTriggerType(triggerType);
        plan.setStatus(autoExecute ? "RUNNING" : "COMPLETED");
        plan.setTitleKeywords(titleKeywords.isEmpty() ? null : titleKeywords);
        plan.setTitleLevel(groupByTitle ? titleLevel : null);
        plan.setSummary(StringUtils.hasText(dispatchPlan.getSummary()) ? dispatchPlan.getSummary() : "按项目模块分批派单");
        plan.setBatchCount(dispatchPlan.getBatches().size());
        plan.setTotal(candidates.size());
        plan.setSucceeded(0);
        plan.setFailed(0);
        plan.setSkipped(0);
        plan.setAutoExecute(autoExecute);
        plan.setCreatedAt(LocalDateTime.now());
        if (!autoExecute) {
            plan.setFinishedAt(LocalDateTime.now());
        }
        planMapper.insert(plan);

        Map<Long, Bug> bugMap = candidates.stream().collect(Collectors.toMap(Bug::getId, b -> b, (a, b) -> a));
        int batchNo = 0;
        for (CodexDispatchExecutor.Batch batch : dispatchPlan.getBatches()) {
            batchNo++;
            for (Long bugId : batch.getBugIds()) {
                Bug bug = bugMap.get(bugId);
                if (bug == null) {
                    continue;
                }
                CodexDispatchItem item = new CodexDispatchItem();
                item.setPlanId(plan.getId());
                item.setBatchNo(batchNo);
                item.setModuleId(batch.getModuleId());
                item.setModuleName(batch.getModuleName());
                item.setTitleGroup(batch.getTitleGroup());
                item.setBugId(bugId);
                item.setBugTitle(bug.getTitle());
                item.setReason(batch.getReason());
                item.setStatus("PENDING");
                item.setCreatedAt(LocalDateTime.now());
                itemMapper.insert(item);
            }
        }
        log.info("Codex 派单计划已创建 planId={} 触发={} 批次={} 缺陷={} 自动执行={} 说明={}",
                plan.getId(), triggerType, batchNo, candidates.size(), autoExecute, plan.getSummary());
        if (autoExecute) {
            // 等事务提交后再启动后台执行，避免读不到刚落库的计划与明细
            Long planId = plan.getId();
            String acceptanceCopy = acceptance;
            String key = journalKey(plan);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        submitPlan(planId, key, acceptanceCopy, userId);
                    }
                });
            } else {
                submitPlan(planId, key, acceptanceCopy, userId);
            }
        }
        return detail(plan.getId());
    }

    /** 手动启动一个“仅生成计划”的待执行项 */
    public CodexDispatchResult execute(Long planId, String acceptance) {
        Long userId = UserContext.get() == null ? null : UserContext.get().getId();
        CodexDispatchPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw new BizException(404, "派单计划不存在");
        }
        long pending = itemMapper.selectCount(Wrappers.<CodexDispatchItem>lambdaQuery()
                .eq(CodexDispatchItem::getPlanId, planId)
                .eq(CodexDispatchItem::getStatus, "PENDING"));
        if (pending == 0) {
            throw new BizException(409, "该计划没有待执行的分配项");
        }
        plan.setStatus("RUNNING");
        plan.setAutoExecute(true);
        plan.setFinishedAt(null);
        planMapper.updateById(plan);
        cancelled.remove(planId);
        submitPlan(planId, journalKey(plan), acceptance == null ? "" : acceptance.trim(), userId);
        return detail(planId);
    }

    /** 按项目模块、标题关键词与工作副本筛选可分配的待修复缺陷 */
    private List<Bug> findDispatchableBugs(List<Long> moduleIds, String titleKeywords) {
        List<ProjectModule> modules = moduleMapper.selectList(Wrappers.<ProjectModule>lambdaQuery()
                .eq(ProjectModule::getEnabled, 1));
        if (moduleIds != null && !moduleIds.isEmpty()) {
            Set<Long> wanted = new LinkedHashSet<>(moduleIds);
            modules = modules.stream().filter(m -> wanted.contains(m.getId())).collect(Collectors.toList());
        }
        Long currentUserId = UserContext.get() == null ? null : UserContext.get().getId();
        modules = modules.stream()
                .filter(m -> StringUtils.hasText(workspaceService.resolve(currentUserId, m.getId(), m.getLocalPath()).getLocalPath()))
                .collect(Collectors.toList());
        if (modules.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> moduleIdSet = modules.stream().map(ProjectModule::getId).collect(Collectors.toSet());
        List<Bug> bugs = bugMapper.selectList(Wrappers.<Bug>lambdaQuery().in(Bug::getModuleId, moduleIdSet));
        List<Bug> result = new ArrayList<>();
        for (Bug bug : bugs) {
            if (bug.getFixStatus() != null && DONE_BUG_STATUS.contains(bug.getFixStatus())) {
                continue;
            }
            if (!BugTitleModule.matches(bug.getTitle(), titleKeywords)) {
                continue;
            }
            Long active = taskMapper.selectCount(Wrappers.<FixTask>lambdaQuery()
                    .eq(FixTask::getBugId, bug.getId())
                    .eq(currentUserId != null, FixTask::getUserId, currentUserId)
                    .isNull(currentUserId == null, FixTask::getUserId)
                    .in(FixTask::getStatus, ACTIVE_TASK_STATUS));
            if (active != null && active > 0) {
                continue;
            }
            result.add(bug);
        }
        return result;
    }

    /** 后台串行执行派单计划 */
    private void runPlan(Long planId, String acceptance, Long userId) {
        List<String> acceptanceList = parseAcceptance(acceptance);
        List<CodexDispatchItem> items = itemMapper.selectList(Wrappers.<CodexDispatchItem>lambdaQuery()
                .eq(CodexDispatchItem::getPlanId, planId)
                .orderByAsc(CodexDispatchItem::getBatchNo)
                .orderByAsc(CodexDispatchItem::getId));
        for (CodexDispatchItem item : items) {
            CodexDispatchPlan plan = planMapper.selectById(planId);
            if (plan == null || "CANCELLED".equals(plan.getStatus()) || cancelled.contains(planId)) {
                if ("PENDING".equals(item.getStatus())) {
                    item.setStatus("CANCELLED");
                    item.setMessage("派单计划已取消");
                    item.setFinishedAt(LocalDateTime.now());
                    itemMapper.updateById(item);
                }
                continue;
            }
            if (!"PENDING".equals(item.getStatus())) {
                continue;
            }
            if (isCancelled(planId)) {
                item.setStatus("CANCELLED");
                item.setMessage("派单计划已取消");
                item.setFinishedAt(LocalDateTime.now());
                itemMapper.updateById(item);
                continue;
            }
            String blocked = FixGate.blockReason(bugMapper.selectById(item.getBugId()));
            if (blocked != null) {
                item.setStatus("SKIPPED");
                item.setMessage(blocked);
                item.setFinishedAt(LocalDateTime.now());
                itemMapper.updateById(item);
                refreshCounters(planId);
                continue;
            }
            item.setStatus("RUNNING");
            item.setMessage("第 " + item.getBatchNo() + " 批 · 正在由 Cursor 修改本地工作副本");
            itemMapper.updateById(item);
            log.info("Codex 派单执行 planId={} batch={} bugId={} module={}",
                    planId, item.getBatchNo(), item.getBugId(), item.getModuleName());
            AutoFixResult result = null;
            try {
                if (isCancelled(planId)) {
                    item.setStatus("CANCELLED");
                    item.setMessage("派单计划已取消");
                    item.setFinishedAt(LocalDateTime.now());
                    itemMapper.updateById(item);
                    refreshCounters(planId);
                    continue;
                }
                result = autoFixService.autoFix(item.getBugId(), acceptanceList, userId, () -> isCancelled(planId));
                if (result != null) {
                    item.setTaskId(result.getTask() == null ? null : result.getTask().getId());
                    item.setChatId(result.getChatId());
                    item.setMessage(result.getMessage());
                    item.setChangedFiles(result.getChangedFiles());
                    boolean ok = Boolean.TRUE.equals(result.getExecSucceeded())
                            || Boolean.TRUE.equals(result.getTestPassed());
                    item.setStatus(ok ? "SUCCESS" : "FAILED");
                } else {
                    item.setStatus("CANCELLED");
                    item.setMessage("派单计划已取消");
                }
            } catch (Exception e) {
                item.setStatus("FAILED");
                item.setMessage(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                log.warn("Codex 派单单项失败 planId={} bugId={} reason={}", planId, item.getBugId(), item.getMessage());
            } finally {
                if (isCancelled(planId) && item.getBugId() != null) {
                    taskService.releaseInProgress(List.of(item.getBugId()), userId);
                }
            }
            item.setFinishedAt(LocalDateTime.now());
            itemMapper.updateById(item);
            refreshCounters(planId);
            if (result != null && Boolean.TRUE.equals(result.getQuotaExhausted())) {
                // 额度用尽时暂停，剩余项保留为待执行
                break;
            }
        }
        finishPlan(planId);
    }

    private List<String> parseAcceptance(String acceptance) {
        if (!StringUtils.hasText(acceptance)) {
            return Collections.emptyList();
        }
        return Arrays.stream(acceptance.split("[\\r\\n;；]+"))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .collect(Collectors.toList());
    }

    private void refreshCounters(Long planId) {
        CodexDispatchPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            return;
        }
        List<CodexDispatchItem> items = itemMapper.selectList(Wrappers.<CodexDispatchItem>lambdaQuery()
                .eq(CodexDispatchItem::getPlanId, planId));
        int succeeded = (int) items.stream().filter(i -> "SUCCESS".equals(i.getStatus())).count();
        int failed = (int) items.stream().filter(i -> "FAILED".equals(i.getStatus())).count();
        int skipped = (int) items.stream().filter(i -> "SKIPPED".equals(i.getStatus()) || "CANCELLED".equals(i.getStatus())).count();
        int processed = (int) items.stream().filter(i -> !"PENDING".equals(i.getStatus()) && !"RUNNING".equals(i.getStatus())).count();
        plan.setSucceeded(succeeded);
        plan.setFailed(failed);
        plan.setSkipped(skipped);
        plan.setTotal(items.size());
        plan.setProcessed(processed);
        planMapper.updateById(plan);
    }

    private void finishPlan(Long planId) {
        refreshCounters(planId);
        CodexDispatchPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            return;
        }
        boolean wasCancelled = isCancelled(planId);
        if (!"CANCELLED".equals(plan.getStatus())) {
            plan.setStatus(wasCancelled ? "CANCELLED" : "COMPLETED");
        }
        plan.setFinishedAt(LocalDateTime.now());
        planMapper.updateById(plan);
        if (wasCancelled) {
            List<Long> allBugIds = itemMapper.selectList(Wrappers.<CodexDispatchItem>lambdaQuery()
                    .eq(CodexDispatchItem::getPlanId, planId))
                    .stream().map(CodexDispatchItem::getBugId).filter(Objects::nonNull).distinct().toList();
            taskService.releaseInProgress(allBugIds, plan.getUserId());
        }
        cancelled.remove(planId);
        log.info("Codex 派单计划结束 planId={} status={} 成功={} 失败={} 跳过={}",
                planId, plan.getStatus(), plan.getSucceeded(), plan.getFailed(), plan.getSkipped());
    }

    private void requireOwner(CodexDispatchPlan plan) {
        if (plan == null) {
            throw new BizException(404, "派单计划不存在");
        }
        Long me = UserContext.get() == null ? null : UserContext.get().getId();
        if (plan.getUserId() != null && me != null && !plan.getUserId().equals(me)) {
            throw new BizException(404, "派单计划不存在或不属于当前账号");
        }
    }

    public void cancel(Long planId) {
        CodexDispatchPlan plan = planMapper.selectById(planId);
        requireOwner(plan);
        if (!"RUNNING".equals(plan.getStatus())) {
            throw new BizException(409, "只有执行中的派单计划可以取消");
        }
        cancelled.add(planId);
        plan.setStatus("CANCELLED");
        planMapper.updateById(plan);
        List<CodexDispatchItem> items = itemMapper.selectList(Wrappers.<CodexDispatchItem>lambdaQuery()
                .eq(CodexDispatchItem::getPlanId, planId));
        for (CodexDispatchItem item : items) {
            if ("PENDING".equals(item.getStatus()) || "RUNNING".equals(item.getStatus())) {
                item.setStatus("CANCELLED");
                item.setMessage("派单计划已取消");
                item.setFinishedAt(LocalDateTime.now());
                itemMapper.updateById(item);
            }
        }
        List<Long> affectedBugIds = items.stream().map(CodexDispatchItem::getBugId)
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        int released = taskService.releaseInProgress(affectedBugIds, plan.getUserId());
        refreshCounters(planId);
        log.info("Codex 派单收到取消请求 planId={} 释放进行中任务={}", planId, released);
    }

    /** 派单计划是否已取消（内存标记 + 数据库状态双保险） */
    private boolean isCancelled(Long planId) {
        if (cancelled.contains(planId)) {
            return true;
        }
        CodexDispatchPlan plan = planMapper.selectById(planId);
        return plan != null && "CANCELLED".equals(plan.getStatus());
    }

    public CodexDispatchResult detail(Long planId) {
        CodexDispatchPlan plan = planMapper.selectById(planId);
        requireOwner(plan);
        List<CodexDispatchItem> items = itemMapper.selectList(Wrappers.<CodexDispatchItem>lambdaQuery()
                .eq(CodexDispatchItem::getPlanId, planId)
                .orderByAsc(CodexDispatchItem::getBatchNo)
                .orderByAsc(CodexDispatchItem::getId));
        fillSourceBugIds(items);
        CodexDispatchResult result = new CodexDispatchResult();
        result.setPlan(plan);
        result.setItems(items);
        return result;
    }

    /** 回填禅道缺陷编号，保证派单计划界面与缺陷列表「编号」列口径一致 */
    private void fillSourceBugIds(List<CodexDispatchItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (CodexDispatchItem item : items) {
            if (item.getBugId() != null) {
                ids.add(item.getBugId());
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, Long> sourceById = new HashMap<>();
        for (Bug bug : bugMapper.selectBatchIds(ids)) {
            sourceById.put(bug.getId(), bug.getSourceBugId() == null ? bug.getId() : bug.getSourceBugId());
        }
        for (CodexDispatchItem item : items) {
            item.setSourceBugId(sourceById.getOrDefault(item.getBugId(), item.getBugId()));
        }
    }

    public List<CodexDispatchPlan> list() {
        Long me = UserContext.get() == null ? null : UserContext.get().getId();
        return planMapper.selectList(Wrappers.<CodexDispatchPlan>lambdaQuery()
                .and(me != null, w -> w.eq(CodexDispatchPlan::getUserId, me).or().isNull(CodexDispatchPlan::getUserId))
                .orderByDesc(CodexDispatchPlan::getCreatedAt)
                .last("limit 50"));
    }

    /** 列出当前可派单缺陷标题中的业务模块分组及数量，供前端快捷选择 */
    public List<Map<String, Object>> titleGroups(int level) {
        int safeLevel = Math.max(0, Math.min(3, level));
        List<Bug> candidates = findDispatchableBugs(null, "");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Bug bug : candidates) {
            String group = BugTitleModule.groupOf(bug.getTitle(), safeLevel);
            if (StringUtils.hasText(group)) {
                counts.merge(group, 1, Integer::sum);
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        counts.forEach((name, count) -> {
            Map<String, Object> row = new HashMap<>();
            row.put("name", name);
            row.put("count", count);
            result.add(row);
        });
        return result;
    }
}
