package cn.bugflow.bug.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import cn.bugflow.bug.dto.SyncResult;
import cn.bugflow.bug.dto.ZentaoConnection;
import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.BugHistory;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.entity.Requirement;
import cn.bugflow.bug.entity.SyncLog;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.bug.mapper.RequirementMapper;
import cn.bugflow.bug.mapper.SyncLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
@RequiredArgsConstructor
public class SyncService {

    private final ZentaoClient zentaoClient;
    private final BugMapper bugMapper;
    private final RequirementMapper requirementMapper;
    private final ProjectModuleMapper moduleMapper;
    private final SyncLogMapper syncLogMapper;
    private final CredentialCrypto credentialCrypto;
    private final ZentaoImageService zentaoImageService;
    private final SharedImageService sharedImageService;
    private final ZentaoHtmlSanitizer htmlSanitizer;
    private final BugHistoryService bugHistoryService;

    /** 单线程串行补拉操作历史，避免与缺陷主同步争抢禅道连接，也不阻塞同步接口返回 */
    private final ExecutorService historyExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bugflow-history-sync");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean historyRunning = new AtomicBoolean(false);
    private final AtomicLong historyBugsDone = new AtomicLong(0);
    private final AtomicLong historyRowsAdded = new AtomicLong(0);
    private final AtomicInteger historyBugsFailed = new AtomicInteger(0);
    private volatile long historyTotal = 0;
    private volatile String historyLastError = null;

    @Value("${zentao.sync-enabled:false}")
    private boolean syncEnabled;

    @Scheduled(fixedDelayString = "${zentao.sync-interval-ms:900000}", initialDelay = 60000)
    public void scheduledSync() {
        if (!syncEnabled) {
            return;
        }
        try {
            sync();
        } catch (Exception e) {
            log.warn("定时同步失败: {}", e.getMessage());
        }
    }

    public List<SyncLog> recentLogs() {
        return syncLogMapper.selectList(Wrappers.<SyncLog>lambdaQuery()
                .orderByDesc(SyncLog::getId)
                .last("limit 20"));
    }

    public SyncResult sync() {
        SyncResult result = new SyncResult();
        SyncLog logRow = new SyncLog();
        logRow.setStartedAt(LocalDateTime.now());
        long start = System.currentTimeMillis();
        try {
            List<ProjectModule> modules = moduleMapper.selectList(
                    Wrappers.<ProjectModule>lambdaQuery()
                            .eq(ProjectModule::getEnabled, 1)
                            .isNotNull(ProjectModule::getZentaoProductId));
            for (ProjectModule module : modules) {
                // 未配置连接的项目直接跳过，避免单个项目拖垮整批同步
                ZentaoConnection conn = connectionFor(module);
                if (conn == null || !conn.configured()) {
                    result.setSkippedProjects(result.getSkippedProjects() + 1);
                    log.info("项目 {} 未配置问题记录地址且无全局配置，本次跳过", module.getCode());
                    continue;
                }
                // 项目级容错：某个项目连接失败不影响其它项目继续同步
                try {
                    boolean byProject = "project".equalsIgnoreCase(module.getSourceType());
                    int page = 1;
                    while (page <= 50) {
                        List<Map<String, Object>> rows = byProject
                                ? zentaoClient.fetchProjectBugs(conn, module.getZentaoProductId(), page, 100)
                                : zentaoClient.fetchBugs(conn, module.getZentaoProductId(), page, 100);
                        if (rows.isEmpty()) {
                            break;
                        }
                        result.setFetched(result.getFetched() + rows.size());
                        for (Map<String, Object> row : rows) {
                            applyRow(module, row, result, conn);
                        }
                        page++;
                    }

                    page = 1;
                    while (page <= 50) {
                        List<Map<String, Object>> rows = byProject
                                ? zentaoClient.fetchProjectStories(conn, module.getZentaoProductId(), page, 100)
                                : zentaoClient.fetchStories(conn, module.getZentaoProductId(), page, 100);
                        if (rows.isEmpty()) {
                            break;
                        }
                        result.setFetched(result.getFetched() + rows.size());
                        for (Map<String, Object> row : rows) {
                            applyStoryRow(module, row, result, conn);
                        }
                        page++;
                    }
                } catch (Exception e) {
                    result.setSkipped(result.getSkipped() + 1);
                    String msg = "项目[" + module.getCode() + "]同步失败：" + e.getMessage();
                    result.appendError(msg);
                    log.warn(msg);
                }
            }
            // 同步者本机的历史截图一并补入共享库，供其他成员本机按需落地
            try {
                int shared = sharedImageService.shareLocalDirectory();
                result.setSharedImages(shared);
                result.setSharedImagesTotal(sharedImageService.count());
                log.info("同步完成，本机已有截图补入共享库 {} 张，共享库共 {} 张", shared, result.getSharedImagesTotal());
            } catch (Exception e) {
                log.warn("本机已有截图补入共享库失败: {}", e.getMessage());
            }
            // 历史补拉只针对本地已入库的缺陷，后台单线程串行执行，不阻塞同步接口返回
            result.setHistoryQueued(submitHistorySync("sync"));
        } catch (Exception e) {
            result.setError(e.getMessage());
            log.warn("同步失败: {}", e.getMessage());
        } finally {
            logRow.setFinishedAt(LocalDateTime.now());
            logRow.setFetched(result.getFetched());
            logRow.setInserted(result.getInserted());
            logRow.setUpdatedCount(result.getUpdated());
            logRow.setSkipped(result.getSkipped());
            logRow.setError(result.getError());
            logRow.setDurationMs(System.currentTimeMillis() - start);
            syncLogMapper.insert(logRow);
        }
        return result;
    }

    private void applyRow(ProjectModule module, Map<String, Object> row, SyncResult result, ZentaoConnection conn) {
        Long sourceId = asLong(row.get("id"));
        if (sourceId == null) {
            result.setSkipped(result.getSkipped() + 1);
            return;
        }
        Bug existing = bugMapper.selectOne(Wrappers.<Bug>lambdaQuery()
                .eq(Bug::getSourceSystem, "zentao")
                .eq(Bug::getSourceBugId, sourceId)
                .last("limit 1"));
        Bug bug = existing == null ? new Bug() : existing;
        bug.setModuleId(module.getId());
        bug.setSourceSystem("zentao");
        bug.setSourceBugId(sourceId);
        bug.setTitle(asStr(row.get("title")));
        bug.setSeverity(normalizeSeverity(row.get("severity")));
        bug.setPriority(normalizePriority(row.get("pri") != null ? row.get("pri") : row.get("priority")));
        bug.setSourceStatus(normalize(asStr(row.get("status"))));
        bug.setSourceStatusName(normalizeStatusName(row.get("statusName"), row.get("status")));
        bug.setResolveStatus(resolveStatus(row));
        bug.setConfirmStatus(confirmStatus(row));
        String stepsHtml = htmlSanitizer.rich(joinSteps(row.get("steps"), row.get("description")));
        bug.setSteps(zentaoImageService.localizeImages(stepsHtml, conn));
        bug.setAssignee(normalize(asUser(row.get("assignedTo"))));
        bug.setChangedDate(firstDateTime(row.get("changedDate"), row.get("lastEditedDate"), row.get("openedDate")));
        bug.setZentaoUrl(buildIssueUrl(module, "bug", sourceId));
        if (existing == null) {
            bug.setFixStatus("PENDING");
            bugMapper.insert(bug);
            result.setInserted(result.getInserted() + 1);
        } else {
            bugMapper.updateById(bug);
            result.setUpdated(result.getUpdated() + 1);
        }
    }

    private void applyStoryRow(ProjectModule module, Map<String, Object> row, SyncResult result, ZentaoConnection conn) {
        Long sourceId = asLong(row.get("id"));
        if (sourceId == null) {
            result.setSkipped(result.getSkipped() + 1);
            return;
        }
        Requirement existing = requirementMapper.selectOne(Wrappers.<Requirement>lambdaQuery()
                .eq(Requirement::getSourceSystem, "zentao")
                .eq(Requirement::getSourceStoryId, sourceId)
                .last("limit 1"));
        Requirement requirement = existing == null ? new Requirement() : existing;
        requirement.setModuleId(module.getId());
        requirement.setSourceSystem("zentao");
        requirement.setSourceStoryId(sourceId);
        requirement.setTitle(asStr(row.get("title")));
        String descHtml = htmlSanitizer.rich(joinSteps(row.get("description"), row.get("spec")));
        requirement.setDescription(zentaoImageService.localizeImages(descHtml, conn));
        requirement.setSourceStatus(normalize(asStr(row.get("status"))));
        requirement.setStatus(normalizeStoryStatus(requirement.getSourceStatus()));
        requirement.setPriority(normalizePriority(row.get("pri") != null ? row.get("pri") : row.get("priority")));
        requirement.setAssignee(normalize(asUser(row.get("assignedTo"))));
        requirement.setChangedDate(firstDateTime(row.get("changedDate"), row.get("lastEditedDate"), row.get("openedDate")));
        requirement.setZentaoUrl(buildIssueUrl(module, "story", sourceId));
        if (existing == null) {
            requirementMapper.insert(requirement);
            result.setInserted(result.getInserted() + 1);
            result.setStoryInserted(result.getStoryInserted() + 1);
        } else {
            requirementMapper.updateById(requirement);
            result.setUpdated(result.getUpdated() + 1);
            result.setStoryUpdated(result.getStoryUpdated() + 1);
        }
    }

    /** 禅道 story 状态收敛为本地统一状态 */
    private String normalizeStoryStatus(String source) {
        if (source == null || source.isBlank()) {
            return "DRAFT";
        }
        String value = source.trim().toLowerCase();
        if (value.contains("closed") || value.contains("verified") || value.contains("tested") || value.contains("developed")) {
            return "DONE";
        }
        if (value.contains("review") || value.contains("scheduled")) {
            return "REVIEWING";
        }
        if (value.contains("develop") || value.contains("active") || value.contains("changed")) {
            return "DEVELOPING";
        }
        if (value.contains("test")) {
            return "TESTING";
        }
        return "DRAFT";
    }

    /** 优先使用项目自己的问题记录地址，未配置时回退到全局连接 */
    private ZentaoConnection connectionFor(ProjectModule module) {
        if (module.getIssueUrl() != null && !module.getIssueUrl().isBlank()) {
            return new ZentaoConnection(module.getIssueUrl(), module.getIssueAccount(),
                    credentialCrypto.decrypt(moduleMapper.selectPasswordById(module.getId())));
        }
        return zentaoClient.defaultConnection();
    }

    /** 生成缺陷/需求在问题记录系统中的可点击原链接 */
    private String buildIssueUrl(ProjectModule module, String type, Long id) {
        String base = module.getIssueUrl();
        if (base != null && !base.isBlank()) {
            String prefix = base.trim().replaceAll("/+$", "");
            String moduleName = "bug".equals(type) ? "bug" : "story";
            return prefix + "/index.php?m=" + moduleName + "&f=view&id=" + id;
        }
        return "zentao://" + type + "/" + id;
    }

    private String joinSteps(Object steps, Object description) {
        String a = asStr(steps);
        String b = asStr(description);
        if (a == null) return b;
        if (b == null) return a;
        return a + "\n" + b;
    }

    private String normalize(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private String asStr(Object v) {
        if (v == null) return null;
        if (v instanceof Map<?, ?> map) {
            // 禅道部分版本把 assignedTo 等返回为 {account, realname} 对象
            Object realname = map.get("realname");
            if (realname != null && !String.valueOf(realname).isBlank()) return String.valueOf(realname);
            Object account = map.get("account");
            return account == null ? null : String.valueOf(account);
        }
        return String.valueOf(v);
    }

    /** assignedTo 兼容字符串账号与对象两种形态 */
    private String asUser(Object v) {
        return asStr(v);
    }

    /** 禅道 severity 为数字 1-4（1致命/2严重/3一般/4轻微），兼容已有的中文值 */
    private String normalizeSeverity(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return switch (s) {
            case "1" -> "致命";
            case "2" -> "严重";
            case "3" -> "一般";
            case "4" -> "轻微";
            default -> s;
        };
    }

    /** 禅道 pri 为数字 1-4（1最高/4最低），兼容已有的中文值 */
    private String normalizePriority(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return switch (s) {
            case "1" -> "高";
            case "2" -> "中";
            case "3" -> "低";
            default -> s;
        };
    }

    /**
     * 禅道解决维度：resolution 非空即「已解决」（closed/delay 等均带 resolution），
     * 否则「未解决」（active/confirmed 无 resolution）。
     */
    private String resolveStatus(Map<String, Object> row) {
        String resolution = normalize(asStr(row.get("resolution")));
        return resolution == null ? "UNSOLVED" : "SOLVED";
    }

    /** 禅道确认维度：confirmed=1 为「已确认」，否则「未确认」 */
    private String confirmStatus(Map<String, Object> row) {
        Object confirmed = row.get("confirmed");
        if (confirmed == null) return "UNCONFIRMED";
        String v = String.valueOf(confirmed).trim();
        return "1".equals(v) || "true".equalsIgnoreCase(v) ? "CONFIRMED" : "UNCONFIRMED";
    }

    /** 中文状态名：优先用禅道 statusName，缺失时按英文 status 兜底映射 */
    private String normalizeStatusName(Object name, Object status) {
        String n = normalize(asStr(name));
        if (n != null) return n;
        String s = normalize(asStr(status));
        if (s == null) return null;
        return switch (s.toLowerCase()) {
            case "closed" -> "已关闭";
            case "resolved" -> "已解决";
            case "delay" -> "过期Bug";
            case "active" -> "激活";
            case "confirmed" -> "已确认";
            case "reopened" -> "重新打开";
            default -> s;
        };
    }

    /**
     * 提交后台单线程历史补拉：只处理本地已入库、且尚无历史记录的缺陷，
     * 避免对禅道全量列表（含大量非本系统缺陷）逐个请求造成卡死。
     */
    private int submitHistorySync(String source) {
        if (!historyRunning.compareAndSet(false, true)) {
            log.info("禅道历史补拉仍在进行，跳过重复提交（触发源：{}）", source);
            return 0;
        }
        try {
            List<Bug> bugs = bugMapper.selectList(Wrappers.<Bug>lambdaQuery()
                    .eq(Bug::getSourceSystem, "zentao")
                    .select(Bug::getModuleId, Bug::getSourceBugId)
                    .orderByDesc(Bug::getChangedDate));
            Set<Long> synced = bugHistoryService.syncedBugIds();
            Map<Long, ProjectModule> moduleCache = new HashMap<>();
            List<HistoryJob> jobs = new ArrayList<>();
            Set<Long> seen = new HashSet<>();
            for (Bug b : bugs) {
                Long sid = b.getSourceBugId();
                if (sid == null || !seen.add(sid) || synced.contains(sid)) continue;
                ProjectModule module = moduleCache.computeIfAbsent(b.getModuleId(), moduleMapper::selectById);
                if (module == null) continue;
                ZentaoConnection conn = connectionFor(module);
                if (conn == null || !conn.configured()) continue;
                jobs.add(new HistoryJob(conn, sid));
            }
            historyTotal = jobs.size();
            historyBugsDone.set(0);
            historyRowsAdded.set(0);
            historyBugsFailed.set(0);
            historyLastError = null;
            historyExecutor.submit(() -> {
                try {
                    runHistoryJobs(jobs);
                } finally {
                    historyRunning.set(false);
                }
            });
            log.info("提交禅道历史补拉 {} 条缺陷（触发源：{}）", jobs.size(), source);
            return jobs.size();
        } catch (Exception e) {
            historyRunning.set(false);
            log.warn("提交禅道历史补拉失败: {}", e.getMessage());
            return 0;
        }
    }

    /** 后台串行补拉每个缺陷的操作历史与评论；单条失败不影响其它缺陷 */
    private void runHistoryJobs(List<HistoryJob> jobs) {
        int changed = 0;
        for (HistoryJob job : jobs) {
            try {
                int n = bugHistoryService.sync(job.conn(), job.sourceBugId());
                if (n < 0) {
                    historyBugsFailed.incrementAndGet();
                } else {
                    changed += n;
                    historyRowsAdded.addAndGet(n);
                }
            } catch (Exception e) {
                historyBugsFailed.incrementAndGet();
                historyLastError = "bugId=" + job.sourceBugId() + "：" + e.getMessage();
                log.warn("补拉禅道缺陷历史失败 bugId={}: {}", job.sourceBugId(), e.getMessage());
            } finally {
                historyBugsDone.incrementAndGet();
            }
        }
        // 历史截图落地后回填共享库，确保其他成员本机缺图时可从共享库拉取
        try {
            sharedImageService.shareLocalDirectory();
        } catch (Exception e) {
            log.warn("历史补拉后本机截图回填共享库失败: {}", e.getMessage());
        }
        log.info("禅道历史补拉完成 bugs={} 新增记录={} 失败={}", jobs.size(), changed, historyBugsFailed.get());
    }

    /** 历史补拉实时进度，供前端展示与轮询 */
    public Map<String, Object> historyStatus() {
        Map<String, Object> status = new HashMap<>();
        status.put("running", historyRunning.get());
        status.put("total", historyTotal);
        status.put("done", historyBugsDone.get());
        status.put("rows", historyRowsAdded.get());
        status.put("failed", historyBugsFailed.get());
        status.put("lastError", historyLastError == null ? "" : historyLastError);
        return status;
    }

    /** 手动触发一次全量历史补拉（仅补尚无历史的缺陷） */
    public Map<String, Object> syncAllHistories() {
        submitHistorySync("manual");
        return historyStatus();
    }

    /** 详情打开时按需立即补拉单个缺陷的历史记录 */
    public List<BugHistory> syncHistoryForBug(Long bugId) {
        Bug bug = bugMapper.selectById(bugId);
        if (bug == null) {
            throw new cn.bugflow.framework.common.BizException(404, "缺陷不存在");
        }
        ProjectModule module = moduleMapper.selectById(bug.getModuleId());
        if (module == null) return List.of();
        ZentaoConnection conn = connectionFor(module);
        if (conn == null || !conn.configured()) return List.of();
        // 补拉历史时顺带把本机已有截图补入共享库，便于其他成员直接查看
        try {
            sharedImageService.shareLocalDirectory();
        } catch (Exception e) {
            log.warn("从禅道刷新时补入本机截图失败: {}", e.getMessage());
        }
        bugHistoryService.sync(conn, bug.getSourceBugId());
        return bugHistoryService.listByBug(bug.getSourceBugId());
    }

    private record HistoryJob(ZentaoConnection conn, Long sourceBugId) {
    }

    /** 从多个候选字段里取第一个能解析的时间 */
    private LocalDateTime firstDateTime(Object... values) {
        for (Object v : values) {
            LocalDateTime dt = asDateTime(v);
            if (dt != null) return dt;
        }
        return null;
    }

    private Long asLong(Object v) {
        if (v == null) return null;
        try {
            return Long.valueOf(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDateTime asDateTime(Object v) {
        String s = asStr(v);
        if (s == null || s.isBlank()) return null;
        // 禅道 REST 返回 ISO 带 Z 的 UTC 时间，如 2026-12-21T02:41:12Z
        try {
            return java.time.OffsetDateTime.parse(s, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime();
        } catch (Exception ignored) {
            // 尝试下一种格式
        }
        for (DateTimeFormatter f : new DateTimeFormatter[]{
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME}) {
            try {
                return LocalDateTime.parse(s, f);
            } catch (Exception ignored) {
                // 尝试下一种格式
            }
        }
        return null;
    }
}
