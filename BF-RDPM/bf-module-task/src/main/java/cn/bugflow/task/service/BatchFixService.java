package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.AutoFixResult;
import cn.bugflow.task.dto.BatchFixRequest;
import cn.bugflow.task.dto.BatchFixResult;
import cn.bugflow.task.entity.FixBatch;
import cn.bugflow.task.entity.FixBatchItem;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixBatchItemMapper;
import cn.bugflow.task.mapper.FixBatchMapper;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 批量修复：一次提交多个缺陷，单线程串行执行（同一本地工作副本不允许并发写）。
 * - 建批次时快速返回，实际修复在后台线程逐个进行，进度实时落库供前端轮询。
 * - 默认按优先级执行；单个缺陷失败后可选择继续或停止；已有进行中任务或已修复的缺陷标记为跳过。
 * - 支持取消：取消后剩余未开始的项标记为 CANCELLED，正在执行的一项完成后停止。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BatchFixService {

    /** 仅真正占用本地工作副本的状态才算「进行中」；LOCAL_FIXED 是已完成的本地修复终态，不阻塞再次修复 */
    private static final Set<String> ACTIVE_STATUS = Set.of("CREATED", "ASSIGNED", "FIXING");
    private static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 单线程串行执行器：保证同一时刻只有一个缺陷在工作副本中被修改 */
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bugflow-batch-fix");
        t.setDaemon(true);
        return t;
    });
    /** 被取消的批次 ID 集合 */
    private final Set<Long> cancelled = ConcurrentHashMap.newKeySet();

    private final FixBatchMapper batchMapper;
    private final FixBatchItemMapper itemMapper;
    private final FixTaskMapper taskMapper;
    private final BugMapper bugMapper;
    private final AutoFixService autoFixService;
    private final TaskService taskService;
    private final AiExecutorRouter executorRouter;
    private final TaskExtraStore extraStore;
    private final RunJournal journal;

    /** 创建批量修复批次，返回后修复在后台串行进行 */
    @Transactional
    public BatchFixResult create(BatchFixRequest req) {
        Long userId = UserContext.get() == null ? null : UserContext.get().getId();
        if (req == null || req.getBugIds() == null || req.getBugIds().isEmpty()) {
            throw new BizException(400, "请至少选择一个缺陷");
        }
        if (!executorRouter.anyEnabled()) {
            throw new BizException(400, "AI 执行器未启用，请在「系统管理 → AI Provider」启用 cursor 或 orca");
        }
        // 去重并保持顺序
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (Long id : req.getBugIds()) {
            if (id != null) ids.add(id);
        }
        if (ids.isEmpty()) {
            throw new BizException(400, "请至少选择一个有效缺陷");
        }

        String failPolicy = policy(req.getFailPolicy(), "CONTINUE", "STOP", "失败策略");
        String sortPolicy = policy(req.getSortPolicy(), "PRIORITY", "SELECTED", "执行顺序");
        Map<Long, Bug> bugs = new HashMap<>();
        for (Bug bug : bugMapper.selectBatchIds(ids)) {
            bugs.put(bug.getId(), bug);
        }
        List<Long> ordered = new ArrayList<>(ids);
        if ("PRIORITY".equals(sortPolicy)) {
            // 稳定排序：同优先级保持勾选顺序
            ordered.sort(java.util.Comparator.comparingInt(id -> FixGate.priorityRank(bugs.get(id))));
        }

        List<String> acceptance = req.getAcceptance() == null
                ? Collections.emptyList() : req.getAcceptance();

        FixBatch batch = new FixBatch();
        batch.setUserId(userId);
        batch.setName(StringUtils.hasText(req.getName())
                ? req.getName().trim() : "批量修复 " + LocalDateTime.now().format(NAME_TIME));
        batch.setStatus("RUNNING");
        batch.setTotal(ids.size());
        batch.setProcessed(0);
        batch.setSucceeded(0);
        batch.setFailed(0);
        batch.setSkipped(0);
        batch.setAcceptance(acceptance.isEmpty() ? "" : String.join("; ", acceptance));
        batch.setCreatedAt(LocalDateTime.now());
        batchMapper.insert(batch);
        extraStore.saveBatchPolicy(batch.getId(), failPolicy, sortPolicy);

        List<FixBatchItem> items = new ArrayList<>();
        for (Long bugId : ordered) {
            Bug bug = bugs.get(bugId);
            FixBatchItem item = new FixBatchItem();
            item.setBatchId(batch.getId());
            item.setBugId(bugId);
            item.setBugTitle(bug == null ? ("缺陷 #" + bugId) : bug.getTitle());
            item.setCreatedAt(LocalDateTime.now());

            String skipReason = skipReason(bug, bugId, userId);
            if (skipReason != null) {
                item.setStatus("SKIPPED");
                item.setMessage(skipReason);
                item.setFinishedAt(LocalDateTime.now());
            } else {
                item.setStatus("PENDING");
            }
            itemMapper.insert(item);
            items.add(item);
        }

        int skipped = (int) items.stream().filter(i -> "SKIPPED".equals(i.getStatus())).count();
        batch.setSkipped(skipped);
        batch.setProcessed(skipped);
        batchMapper.updateById(batch);

        // 若全部被跳过，直接结束
        if (skipped == items.size()) {
            batch.setStatus("COMPLETED");
            batch.setFinishedAt(LocalDateTime.now());
            batchMapper.updateById(batch);
        } else {
            // 必须等 @Transactional 提交后再提交后台任务，否则后台线程读不到刚插入的批次与明细，会静默空跑
            Long batchId = batch.getId();
            List<String> acceptanceCopy = new ArrayList<>(acceptance);
            String key = journalKey(batch);
            Runnable start = () -> {
                journal.add(RunJournal.BATCH, batchId, key);
                executor.submit(() -> {
                    try {
                        runBatch(batchId, acceptanceCopy, userId, "STOP".equals(failPolicy));
                        journal.remove(RunJournal.BATCH, batchId);
                    } catch (Exception e) {
                        // 保留在清单中，下次启动时回收
                        log.error("批量修复异常中止 batchId={}", batchId, e);
                    }
                });
            };
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        start.run();
                    }
                });
            } else {
                start.run();
            }
        }
        log.info("批量修复已创建 batchId={} 缺陷数={} 跳过={} 验收标准={}", batch.getId(), ids.size(), skipped, acceptance);
        return detail(batch.getId());
    }

    private static String policy(String value, String fallback, String other, String label) {
        if (!StringUtils.hasText(value)) {
            return fallback;
        }
        String v = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!v.equals(fallback) && !v.equals(other)) {
            throw new BizException(400, label + "只支持 " + fallback + " 或 " + other);
        }
        return v;
    }

    private static String journalKey(FixBatch batch) {
        return batch.getUserId() + ":" + batch.getName() + ":" + batch.getTotal();
    }

    /** 判断某个缺陷是否应跳过 */
    private String skipReason(Bug bug, Long bugId, Long userId) {
        if (bug == null) {
            return "缺陷不存在";
        }
        String blocked = FixGate.blockReason(bug);
        if (blocked != null) {
            return blocked;
        }
        Long active = taskMapper.selectCount(Wrappers.<FixTask>lambdaQuery()
                .eq(FixTask::getBugId, bugId)
                .eq(userId != null, FixTask::getUserId, userId)
                .isNull(userId == null, FixTask::getUserId)
                .in(FixTask::getStatus, ACTIVE_STATUS));
        if (active != null && active > 0) {
            return "该缺陷已有进行中的修复任务，已跳过";
        }
        return null;
    }

    /** 后台串行执行批次 */
    private void runBatch(Long batchId, List<String> acceptance, Long userId, boolean stopOnFail) {
        List<FixBatchItem> items = itemMapper.selectList(Wrappers.<FixBatchItem>lambdaQuery()
                .eq(FixBatchItem::getBatchId, batchId)
                .orderByAsc(FixBatchItem::getId));
        String stopReason = null;
        for (FixBatchItem item : items) {
            if (isCancelled(batchId)) {
                markCancelled(item);
                continue;
            }
            FixBatch batch = batchMapper.selectById(batchId);
            if (batch == null || "CANCELLED".equals(batch.getStatus()) || cancelled.contains(batchId)) {
                markCancelled(item);
                continue;
            }
            if (!"PENDING".equals(item.getStatus())) {
                continue;
            }
            // 写 RUNNING 前再确认一次取消标记，避免取消与启动之间的竞态创建新的 FIXING 任务
            if (isCancelled(batchId)) {
                markCancelled(item);
                continue;
            }

            // 排队期间缺陷状态可能已变化，执行前重新检查
            String skip = stopReason != null ? stopReason
                    : skipReason(bugMapper.selectById(item.getBugId()), item.getBugId(), userId);
            if (skip != null) {
                item.setStatus("SKIPPED");
                item.setMessage(skip);
                item.setFinishedAt(LocalDateTime.now());
                itemMapper.updateById(item);
                refreshCounters(batchId);
                continue;
            }

            // 标记进行中
            item.setStatus("RUNNING");
            item.setStartedAt(LocalDateTime.now());
            itemMapper.updateById(item);
            batch.setCurrentBugId(item.getBugId());
            batch.setCurrentBugTitle(item.getBugTitle());
            batchMapper.updateById(batch);
            log.info("批量修复开始 batchId={} bugId={}", batchId, item.getBugId());

            AutoFixResult result = null;
            try {
                // 开始执行前最后一次检查取消；取消发生时绝不创建新的修复任务
                if (isCancelled(batchId)) {
                    item.setStatus("CANCELLED");
                    item.setMessage("批次已取消");
                    item.setFinishedAt(LocalDateTime.now());
                    itemMapper.updateById(item);
                    refreshCounters(batchId);
                    continue;
                }
                result = autoFixService.autoFix(item.getBugId(), acceptance, userId, () -> isCancelled(batchId));
                if (result == null) {
                    item.setStatus("CANCELLED");
                    item.setMessage("批次已取消");
                } else {
                    item.setTaskId(result.getTask() == null ? null : result.getTask().getId());
                    item.setChatId(result.getChatId());
                    item.setMessage(result.getMessage());
                    item.setChangedFiles(result.getChangedFiles());
                    boolean ok = Boolean.TRUE.equals(result.getExecSucceeded())
                            || Boolean.TRUE.equals(result.getTestPassed());
                    item.setStatus(ok ? "SUCCESS" : "FAILED");
                }
            } catch (Exception e) {
                item.setStatus("FAILED");
                item.setMessage(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                log.warn("批量修复单项失败 batchId={} bugId={} reason={}", batchId, item.getBugId(), item.getMessage());
            } finally {
                // 取消可能发生在「本项标记 RUNNING → autoFix 建任务」的窗口内，cancel() 当时查不到任务；
                // 此处执行结束后二次释放，确保不会留下僵尸 FIXING 阻塞后续批次。
                if (isCancelled(batchId) && item.getBugId() != null) {
                    taskService.releaseInProgress(List.of(item.getBugId()), userId);
                }
            }
            item.setFinishedAt(LocalDateTime.now());
            itemMapper.updateById(item);
            refreshCounters(batchId);
            if ("FAILED".equals(item.getStatus())) {
                if (result != null && Boolean.TRUE.equals(result.getQuotaExhausted())) {
                    stopReason = "AI 额度已用尽，剩余缺陷未执行";
                } else if (stopOnFail) {
                    stopReason = "前一项修复失败，按「失败即停」策略未执行";
                }
            }
            log.info("批量修复完成一项 batchId={} bugId={} status={}", batchId, item.getBugId(), item.getStatus());
        }
        finishBatch(batchId);
    }

    /** 回收因本机后端退出而中断的批次；剩余项不自动续跑 */
    public void recoverInterrupted(Long batchId, String key) {
        FixBatch batch = batchMapper.selectById(batchId);
        if (batch == null || !journalKey(batch).equals(key) || batch.getFinishedAt() != null) {
            return;
        }
        for (FixBatchItem item : itemMapper.selectList(Wrappers.<FixBatchItem>lambdaQuery()
                .eq(FixBatchItem::getBatchId, batchId))) {
            if ("RUNNING".equals(item.getStatus())) {
                item.setStatus("FAILED");
                item.setMessage("本机后端退出，执行中断");
            } else if ("PENDING".equals(item.getStatus())) {
                item.setStatus("CANCELLED");
                item.setMessage("本机后端退出，批次中断，未执行");
            } else {
                continue;
            }
            item.setFinishedAt(LocalDateTime.now());
            itemMapper.updateById(item);
        }
        refreshCounters(batchId);
        batchMapper.update(null, Wrappers.<FixBatch>lambdaUpdate()
                .eq(FixBatch::getId, batchId)
                .set("RUNNING".equals(batch.getStatus()), FixBatch::getStatus, "INTERRUPTED")
                .set(FixBatch::getCurrentBugId, null)
                .set(FixBatch::getCurrentBugTitle, null)
                .set(FixBatch::getFinishedAt, LocalDateTime.now()));
        log.info("已回收中断的批次 batchId={}", batchId);
    }

    private void markCancelled(FixBatchItem item) {
        if ("PENDING".equals(item.getStatus())) {
            item.setStatus("CANCELLED");
            item.setMessage("批次已取消");
            item.setFinishedAt(LocalDateTime.now());
            itemMapper.updateById(item);
        }
    }

    /** 重新统计批次计数 */
    private void refreshCounters(Long batchId) {
        FixBatch batch = batchMapper.selectById(batchId);
        if (batch == null) return;
        List<FixBatchItem> items = itemMapper.selectList(Wrappers.<FixBatchItem>lambdaQuery()
                .eq(FixBatchItem::getBatchId, batchId));
        long succeeded = items.stream().filter(i -> "SUCCESS".equals(i.getStatus())).count();
        long failed = items.stream().filter(i -> "FAILED".equals(i.getStatus())).count();
        long skipped = items.stream().filter(i -> "SKIPPED".equals(i.getStatus())).count();
        long cancelled = items.stream().filter(i -> "CANCELLED".equals(i.getStatus())).count();
        long processed = items.stream().filter(i -> !"PENDING".equals(i.getStatus())
                && !"RUNNING".equals(i.getStatus())).count();
        batch.setSucceeded((int) succeeded);
        batch.setFailed((int) failed);
        batch.setSkipped((int) skipped + (int) cancelled);
        batch.setProcessed((int) processed);
        batchMapper.updateById(batch);
    }

    /** 收尾批次 */
    private void finishBatch(Long batchId) {
        refreshCounters(batchId);
        FixBatch batch = batchMapper.selectById(batchId);
        if (batch == null) return;
        boolean wasCancelled = isCancelled(batchId);
        if (!"CANCELLED".equals(batch.getStatus())) {
            batch.setStatus(wasCancelled ? "CANCELLED" : "COMPLETED");
        }
        batch.setCurrentBugId(null);
        batch.setCurrentBugTitle(null);
        batch.setFinishedAt(LocalDateTime.now());
        batchMapper.updateById(batch);
        // 批次最终兜底：已取消时把该批次涉及的全部缺陷的 ACTIVE 任务一次性释放
        if (wasCancelled) {
            List<Long> allBugIds = itemMapper.selectList(Wrappers.<FixBatchItem>lambdaQuery()
                    .eq(FixBatchItem::getBatchId, batchId))
                    .stream().map(FixBatchItem::getBugId).filter(Objects::nonNull).distinct().toList();
            taskService.releaseInProgress(allBugIds, batch.getUserId());
        }
        cancelled.remove(batchId);
        log.info("批量修复批次结束 batchId={} status={} 成功={} 失败={} 跳过={}",
                batchId, batch.getStatus(), batch.getSucceeded(), batch.getFailed(), batch.getSkipped());
    }

    private Long currentUserId() {
        return UserContext.get() == null ? null : UserContext.get().getId();
    }

    private void requireOwner(FixBatch batch) {
        if (batch == null) {
            throw new BizException(404, "批次不存在");
        }
        Long me = currentUserId();
        if (batch.getUserId() != null && me != null && !batch.getUserId().equals(me)) {
            throw new BizException(404, "批次不存在或不属于当前账号");
        }
    }

    /** 取消批次：正在执行的一项完成后停止，剩余项标记取消 */
    public void cancel(Long batchId) {
        FixBatch batch = batchMapper.selectById(batchId);
        requireOwner(batch);
        if (!"RUNNING".equals(batch.getStatus())) {
            throw new BizException(409, "只有执行中的批次可以取消");
        }
        cancelled.add(batchId);
        batch.setStatus("CANCELLED");
        batch.setCurrentBugId(null);
        batch.setCurrentBugTitle(null);
        batchMapper.updateById(batch);
        // 未开始项立即标取消；正在执行项若对应任务仍占用工作副本，一并退回待处理，
        // 避免后台线程异常中断或后端重启后留下僵尸 FIXING，导致后续批次全部被跳过。
        List<FixBatchItem> items = itemMapper.selectList(Wrappers.<FixBatchItem>lambdaQuery()
                .eq(FixBatchItem::getBatchId, batchId));
        for (FixBatchItem item : items) {
            if ("PENDING".equals(item.getStatus())) {
                markCancelled(item);
            } else if ("RUNNING".equals(item.getStatus())) {
                item.setStatus("CANCELLED");
                item.setMessage("批次已取消");
                item.setFinishedAt(LocalDateTime.now());
                itemMapper.updateById(item);
            }
        }
        // 释放范围扩大到批次内全部缺陷：即便任务在取消瞬间尚未创建或归属状态异常，也能一并清理
        List<Long> affectedBugIds = items.stream().map(FixBatchItem::getBugId)
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        int released = taskService.releaseInProgress(affectedBugIds, batch.getUserId());
        refreshCounters(batchId);
        log.info("批量修复收到取消请求 batchId={} 释放进行中任务={}", batchId, released);
    }

    /** 批次是否已取消（内存标记 + 数据库状态双保险） */
    private boolean isCancelled(Long batchId) {
        if (cancelled.contains(batchId)) {
            return true;
        }
        FixBatch batch = batchMapper.selectById(batchId);
        return batch != null && "CANCELLED".equals(batch.getStatus());
    }

    /** 批次详情 */
    public BatchFixResult detail(Long batchId) {
        FixBatch batch = batchMapper.selectById(batchId);
        requireOwner(batch);
        List<FixBatchItem> items = itemMapper.selectList(Wrappers.<FixBatchItem>lambdaQuery()
                .eq(FixBatchItem::getBatchId, batchId)
                .orderByAsc(FixBatchItem::getId));
        fillSourceBugIds(batch, items);
        String[] policies = extraStore.batchPolicy(batchId);
        if (policies != null) {
            batch.setFailPolicy(policies[0]);
            batch.setSortPolicy(policies[1]);
        }
        BatchFixResult result = new BatchFixResult();
        result.setBatch(batch);
        result.setItems(items);
        return result;
    }

    /** 回填禅道缺陷编号，保证批量修复界面与缺陷列表「编号」列口径一致 */
    private void fillSourceBugIds(FixBatch batch, List<FixBatchItem> items) {
        Set<Long> ids = new LinkedHashSet<>();
        if (items != null) {
            for (FixBatchItem item : items) {
                if (item.getBugId() != null) {
                    ids.add(item.getBugId());
                }
            }
        }
        if (batch != null && batch.getCurrentBugId() != null) {
            ids.add(batch.getCurrentBugId());
        }
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, Long> sourceById = new HashMap<>();
        for (Bug bug : bugMapper.selectBatchIds(ids)) {
            sourceById.put(bug.getId(), bug.getSourceBugId() == null ? bug.getId() : bug.getSourceBugId());
        }
        if (items != null) {
            for (FixBatchItem item : items) {
                item.setSourceBugId(sourceById.getOrDefault(item.getBugId(), item.getBugId()));
            }
        }
        if (batch != null && batch.getCurrentBugId() != null) {
            batch.setCurrentSourceBugId(sourceById.getOrDefault(batch.getCurrentBugId(), batch.getCurrentBugId()));
        }
    }

    /** 批次列表（当前账号 + 历史无归属记录，倒序最多 50 条） */
    public List<FixBatch> list() {
        Long me = currentUserId();
        return batchMapper.selectList(Wrappers.<FixBatch>lambdaQuery()
                .and(me != null, w -> w.eq(FixBatch::getUserId, me).or().isNull(FixBatch::getUserId))
                .orderByDesc(FixBatch::getCreatedAt)
                .last("limit 50"));
    }
}
