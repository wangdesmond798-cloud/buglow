package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.ProjectModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 本机 Codex 派单决策器（只读）。
 * 输入按模块分组的待修复缺陷清单，由 Codex 决策者决定分批顺序与分配理由；
 * 后端负责校验归属、限制每批条数并补齐遗漏，保证不跨模块混批、不漏单。
 * 分批计划交给 Orca 统筹执行：为每条缺陷建隔离工作树并动态选定执行 Agent。
 * Codex 全程使用 codex exec -s read-only，只输出分配计划，绝不修改代码。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CodexDispatchExecutor {

    @Value("${ai.codex.enabled:true}")
    private boolean enabled;
    @Value("${ai.codex.command:C:/Program Files/nodejs/node_global/node_modules/@openai/codex/node_modules/@openai/codex-win32-x64/vendor/x86_64-pc-windows-msvc/bin/codex.exe}")
    private String command;
    @Value("${ai.codex.timeout-seconds:600}")
    private long timeoutSeconds;
    @Value("${ai.codex.sandbox:read-only}")
    private String sandbox;
    @Value("${ai.codex.max-per-batch:5}")
    private int maxPerBatch;

    private final ObjectMapper objectMapper;

    public boolean isEnabled() {
        return enabled;
    }

    /** 兼容旧调用：按项目模块分批 */
    public DispatchPlan plan(List<Bug> bugs, Map<Long, ProjectModule> modules, String acceptance) {
        return plan(bugs, modules, acceptance, false, 0);
    }

    /**
     * 生成分批派单计划。
     * @param bugs           待分配缺陷
     * @param modules        模块 ID → 模块信息
     * @param acceptance     统一补充验收标准（可选）
     * @param groupByTitle   是否按标题【业务模块路径】分组分批
     * @param titleLevel     标题路径层级：0=完整路径，1/2/3=前N级
     * @return 标准化的分批计划
     */
    public DispatchPlan plan(List<Bug> bugs, Map<Long, ProjectModule> modules, String acceptance,
                             boolean groupByTitle, int titleLevel) {
        String dimension = groupByTitle ? "标题业务模块" : "项目模块";
        DispatchPlan fallback = defaultPlan(bugs, modules, groupByTitle, titleLevel);
        if (!enabled) {
            fallback.setSummary("Codex 未启用，已按" + dimension + "默认分批");
            return fallback;
        }
        if (!StringUtils.hasText(command)) {
            fallback.setSummary("未配置 Codex 命令，已按" + dimension + "默认分批");
            return fallback;
        }
        try {
            // 缺陷过多时只把代表性样本交给 Codex 决策，其余按分组自动补齐，避免提示词超长
            String context = objectMapper.writeValueAsString(sampleBatches(fallback.getBatches(), 60));
            String prompt = String.format(
                    "你是 BUGFLOW 的任务分配官，负责按【%s】把待修复缺陷分批，交由 Orca 统筹执行。" +
                            "请只做分配决策，不要修改任何文件、不要执行任何写操作，不要执行代码修复。" +
                            "下面是按%s整理好的待修复缺陷清单（JSON，titleGroup 为从缺陷标题【】内解析出的业务模块）：%s。" +
                            "统一补充验收标准：%s。" +
                            "分配规则：1) 同一批次只能包含同一%s（groupKey）的缺陷，不得跨组混批；" +
                            "2) 同组缺陷超过每批 %d 条时拆成多批，按标题语义相关性与严重度排序；" +
                            "3) 同一业务模块通常对应同一片代码，因此批次按顺序串行执行；" +
                            "4) 清单中所有 bugId 都必须被分配，不得遗漏或重复。" +
                            "请严格只输出一个 JSON 对象，不要加 Markdown 代码块或其他文字，格式为：" +
                            "{\"summary\":\"总体分配说明（中文，150字内）\"," +
                            "\"batches\":[{\"groupKey\":\"本组业务模块名\",\"moduleId\":模块ID,\"bugIds\":[缺陷ID列表],\"reason\":\"本批分配理由（中文，60字内）\"}]}。",
                    dimension,
                    dimension,
                    context,
                    StringUtils.hasText(acceptance) ? acceptance.trim() : "无",
                    dimension,
                    Math.max(1, maxPerBatch));
            String text = run(prompt);
            DispatchPlan parsed = parse(text, bugs, modules, groupByTitle, titleLevel);
            if (parsed != null) {
                parsed.setCodexUsed(true);
                log.info("Codex 派单计划生成成功 维度={} 批次数={} 缺陷数={}", dimension, parsed.getBatches().size(), bugs.size());
                return parsed;
            }
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("Codex 派单不可用，已按{}默认分批：{}", dimension, reason);
            fallback.setSummary("Codex 派单暂不可用（" + reason + "），已按" + dimension + "默认分批");
            return fallback;
        }
        fallback.setSummary("Codex 未返回有效分配计划，已按" + dimension + "默认分批");
        return fallback;
    }

    /** 计算一条缺陷的分批归属键（标题业务模块优先，缺失时回退项目模块名） */
    private String groupKeyOf(Bug bug, Map<Long, ProjectModule> modules, boolean groupByTitle, int titleLevel) {
        if (groupByTitle) {
            String titleGroup = BugTitleModule.groupOf(bug.getTitle(), titleLevel);
            if (StringUtils.hasText(titleGroup)) {
                return titleGroup;
            }
        }
        ProjectModule module = modules.get(bug.getModuleId());
        return module == null ? ("模块 #" + bug.getModuleId()) : module.getName();
    }

    /** 从各批次均匀取样，控制交给 Codex 的缺陷量 */
    private List<Map<String, Object>> sampleBatches(List<Batch> batches, int maxBugs) {
        List<Map<String, Object>> sample = new ArrayList<>();
        int count = 0;
        for (Batch batch : batches) {
            if (count >= maxBugs) {
                break;
            }
            int take = Math.min(batch.getBugIds().size(), maxBugs - count);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("groupKey", StringUtils.hasText(batch.getTitleGroup()) ? batch.getTitleGroup() : batch.getModuleName());
            item.put("moduleId", batch.getModuleId());
            item.put("bugIds", new ArrayList<>(batch.getBugIds().subList(0, take)));
            sample.add(item);
            count += take;
        }
        return sample;
    }

    /** 按分组维度生成兜底分批计划 */
    private DispatchPlan defaultPlan(List<Bug> bugs, Map<Long, ProjectModule> modules,
                                     boolean groupByTitle, int titleLevel) {
        Map<String, List<Bug>> grouped = new LinkedHashMap<>();
        Map<String, Long> groupModule = new LinkedHashMap<>();
        for (Bug bug : bugs) {
            String key = groupKeyOf(bug, modules, groupByTitle, titleLevel);
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(bug);
            groupModule.putIfAbsent(key, bug.getModuleId());
        }
        DispatchPlan plan = new DispatchPlan();
        int limit = Math.max(1, maxPerBatch);
        String dimension = groupByTitle ? "标题业务模块" : "项目模块";
        for (Map.Entry<String, List<Bug>> entry : grouped.entrySet()) {
            String name = entry.getKey();
            Long moduleId = groupModule.get(name);
            List<Bug> list = entry.getValue();
            for (int i = 0; i < list.size(); i += limit) {
                List<Long> ids = new ArrayList<>();
                for (Bug b : list.subList(i, Math.min(i + limit, list.size()))) {
                    ids.add(b.getId());
                }
                Batch batch = Batch.of(moduleId, name, ids, "按" + dimension + "「" + name + "」自动分批");
                batch.setTitleGroup(groupByTitle ? name : null);
                plan.getBatches().add(batch);
            }
        }
        plan.setSummary("按" + dimension + "自动分批，共 " + plan.getBatches().size() + " 批");
        return plan;
    }

    /** 解析 Codex 输出，并做分组归属校验、拆批与漏单补齐 */
    private DispatchPlan parse(String text, List<Bug> bugs, Map<Long, ProjectModule> modules,
                               boolean groupByTitle, int titleLevel) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        String candidate = null;
        try {
            candidate = objectMapper.readTree(text).toString();
        } catch (Exception ignored) {
            int start = text.indexOf('{');
            int end = text.lastIndexOf('}');
            if (start >= 0 && end > start) {
                candidate = text.substring(start, end + 1);
            }
        }
        if (candidate == null) {
            return null;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(candidate);
        } catch (Exception e) {
            return null;
        }
        JsonNode batchesNode = root.path("batches");
        if (!batchesNode.isArray() || batchesNode.isEmpty()) {
            return null;
        }

        Map<Long, Bug> bugById = new HashMap<>();
        Map<Long, String> bugGroup = new HashMap<>();
        Map<Long, Long> bugModule = new HashMap<>();
        for (Bug bug : bugs) {
            bugById.put(bug.getId(), bug);
            bugGroup.put(bug.getId(), groupKeyOf(bug, modules, groupByTitle, titleLevel));
            bugModule.put(bug.getId(), bug.getModuleId());
        }
        Set<Long> assigned = new LinkedHashSet<>();
        DispatchPlan plan = new DispatchPlan();
        String summary = root.path("summary").asText("");
        int limit = Math.max(1, maxPerBatch);

        for (JsonNode node : batchesNode) {
            Long moduleId = node.hasNonNull("moduleId") ? node.path("moduleId").asLong() : null;
            String reason = node.path("reason").asText("");
            List<Long> ids = new ArrayList<>();
            JsonNode idsNode = node.path("bugIds");
            if (idsNode.isArray()) {
                for (JsonNode idNode : idsNode) {
                    Long bugId = idNode.isNumber() ? idNode.asLong() : parseLongOrNull(idNode.asText());
                    if (bugId == null || !bugById.containsKey(bugId)) {
                        continue;
                    }
                    // 同一批次只允许同一分组的缺陷；Codex 的 groupKey 命名不精确时以后端解析为准
                    if (!ids.isEmpty() && !bugGroup.get(bugId).equals(bugGroup.get(ids.get(0)))) {
                        continue;
                    }
                    if (moduleId != null && !moduleId.equals(bugModule.get(bugId))) {
                        continue;
                    }
                    if (assigned.add(bugId)) {
                        ids.add(bugId);
                    }
                }
            }
            if (ids.isEmpty()) {
                continue;
            }
            Long firstId = ids.get(0);
            String name = bugGroup.get(firstId);
            Long actualModuleId = moduleId == null ? bugModule.get(firstId) : moduleId;
            if (!StringUtils.hasText(reason)) {
                reason = "Codex 按「" + name + "」分配";
            }
            for (int i = 0; i < ids.size(); i += limit) {
                Batch batch = Batch.of(actualModuleId, name,
                        new ArrayList<>(ids.subList(i, Math.min(i + limit, ids.size()))), reason);
                batch.setTitleGroup(groupByTitle ? name : null);
                plan.getBatches().add(batch);
            }
        }
        if (plan.getBatches().isEmpty()) {
            return null;
        }
        // 补齐 Codex 遗漏的缺陷
        Map<String, List<Long>> missing = new LinkedHashMap<>();
        Map<String, Long> missingModule = new LinkedHashMap<>();
        for (Bug bug : bugs) {
            if (!assigned.contains(bug.getId())) {
                String key = bugGroup.get(bug.getId());
                missing.computeIfAbsent(key, k -> new ArrayList<>()).add(bug.getId());
                missingModule.putIfAbsent(key, bug.getModuleId());
            }
        }
        for (Map.Entry<String, List<Long>> entry : missing.entrySet()) {
            String name = entry.getKey();
            Long moduleId = missingModule.get(name);
            for (int i = 0; i < entry.getValue().size(); i += limit) {
                Batch batch = Batch.of(moduleId, name,
                        new ArrayList<>(entry.getValue().subList(i, Math.min(i + limit, entry.getValue().size()))),
                        "按「" + name + "」补齐未分配缺陷");
                batch.setTitleGroup(groupByTitle ? name : null);
                plan.getBatches().add(batch);
            }
        }
        plan.setSummary(StringUtils.hasText(summary) ? summary.trim()
                : "Codex 按" + (groupByTitle ? "标题业务模块" : "项目模块") + "分批，共 " + plan.getBatches().size() + " 批");
        return plan;
    }

    private Long parseLongOrNull(String text) {
        try {
            return Long.valueOf(text.trim());
        } catch (Exception e) {
            return null;
        }
    }

    /** 调用本机 codex exec（只读沙箱），返回最后一条 agent 消息 */
    private String run(String prompt) {
        Path outFile = null;
        long started = System.currentTimeMillis();
        try {
            outFile = Files.createTempFile("bugflow-codex-dispatch-", ".txt");
            List<String> cmd = new ArrayList<>(Arrays.asList(
                    command, "exec",
                    "--json",
                    "-s", sandbox,
                    "--skip-git-repo-check",
                    "-o", outFile.toString(),
                    prompt));
            log.info("调用本机 Codex 生成按模块分批派单计划 沙箱={}", sandbox);
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            Process process = pb.start();
            process.getOutputStream().close();
            String events = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BizTimeoutException("Codex 派单超时（" + timeoutSeconds + " 秒）");
            }
            String lastMessage = Files.readString(outFile, StandardCharsets.UTF_8).trim();
            log.info("Codex 派单计划返回 exit={} 耗时={}ms 输出长度={}",
                    process.exitValue(), System.currentTimeMillis() - started, lastMessage.length());
            if (process.exitValue() != 0) {
                log.warn("Codex 返回非零退出码={} 摘要={}", process.exitValue(), events.substring(0, Math.min(600, events.length())));
                throw new BizTimeoutException("Codex 执行失败（exit=" + process.exitValue() + "）");
            }
            return lastMessage;
        } catch (BizTimeoutException e) {
            throw e;
        } catch (Exception e) {
            throw new BizTimeoutException("调用本机 Codex 失败：" + e.getMessage());
        } finally {
            if (outFile != null) {
                try {
                    Files.deleteIfExists(outFile);
                } catch (Exception ignored) {
                    // 临时文件清理失败不影响主流程
                }
            }
        }
    }

    /** 仅用于把 Codex 调用异常向上传递并降级，不依赖 framework 模块 */
    private static class BizTimeoutException extends RuntimeException {
        BizTimeoutException(String message) {
            super(message);
        }
    }

    /** Codex 的一批派单 */
    @Data
    public static class Batch {
        private Long moduleId;
        private String moduleName;
        /** 按标题分组时的业务模块路径；按项目模块分批时为 null */
        private String titleGroup;
        private List<Long> bugIds = new ArrayList<>();
        private String reason;

        public static Batch of(Long moduleId, String moduleName, List<Long> bugIds, String reason) {
            Batch b = new Batch();
            b.setModuleId(moduleId);
            b.setModuleName(moduleName);
            b.setBugIds(bugIds);
            b.setReason(reason);
            return b;
        }
    }

    /** 按模块分批的派单计划 */
    @Data
    public static class DispatchPlan {
        private List<Batch> batches = new ArrayList<>();
        private String summary = "";
        private boolean codexUsed;
    }
}
