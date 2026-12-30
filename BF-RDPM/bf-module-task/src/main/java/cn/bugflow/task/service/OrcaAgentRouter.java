package cn.bugflow.task.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Orca 统筹模式下的 Agent 选型器。
 *
 * Orca 只负责工作树隔离与 Agent 终端调度，不自带决策模型；本类根据缺陷特征与
 * Orca 已安装且实际可用的候选 Agent 池，确定本轮由哪个 Agent 执行修复。
 * 选型过程为纯函数，可单测、可审计；结果交给 Orca 的 --agent 参数拉起终端。
 */
public final class OrcaAgentRouter {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    public static final String AUTO = "auto";

    private static final String FRONTEND_KEYWORDS =
            "vue css html 页面 样式 按钮 弹窗 布局 前端 展示 菜单 图标 表格 表单 界面 交互 ui 组件 颜色 字体 响应式";
    private static final String BACKEND_KEYWORDS =
            "java sql 数据库 接口 api 空指针 异常 并发 性能 服务 支付 订单 缓存 事务 后端 漏洞 安全 日志 线程 内存 死锁";
    private static final String ANALYSIS_KEYWORDS =
            "分析 诊断 排查 重构 架构 方案 优化 复杂 根因 定位 设计 评审";

    private OrcaAgentRouter() {
    }

    public static final class Decision {
        private final String agent;
        private final String reason;

        public Decision(String agent, String reason) {
            this.agent = agent;
            this.reason = reason;
        }

        public String getAgent() {
            return agent;
        }

        public String getReason() {
            return reason;
        }
    }

    /** 解析 orca agent installed --json 的 result.agents[].id */
    public static List<String> parseInstalledAgents(String json) {
        List<String> ids = new ArrayList<>();
        if (!StringUtils.hasText(json)) {
            return ids;
        }
        try {
            JsonNode root = MAPPER.readTree(json);
            JsonNode agents = root.path("result").path("agents");
            if (!agents.isArray()) {
                agents = root.path("agents");
            }
            if (agents.isArray()) {
                for (JsonNode item : agents) {
                    String id = item.path("id").asText("").trim();
                    if (StringUtils.hasText(id) && !ids.contains(id)) {
                        ids.add(id);
                    }
                }
            }
        } catch (Exception ignored) {
            // 解析失败时返回空列表，由调用方回退到配置候选池
        }
        return ids;
    }

    /** 解析 config_json 中的 agentPool 数组（按配置顺序即优先级顺序） */
    public static List<String> parsePool(JsonNode cfg) {
        List<String> ids = new ArrayList<>();
        if (cfg == null || !cfg.has("agentPool")) {
            return ids;
        }
        JsonNode pool = cfg.get("agentPool");
        if (pool.isTextual()) {
            for (String part : pool.asText().split("[,，\\s]+")) {
                String id = part.trim();
                if (StringUtils.hasText(id) && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        } else if (pool.isArray()) {
            for (JsonNode item : pool) {
                String id = item.asText("").trim();
                if (StringUtils.hasText(id) && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    /**
     * 选择执行 Agent。
     *
     * @param configuredAgent 配置中的 agent；auto 或空表示自动选型，其余表示固定 Agent
     * @param pool            实际可用的候选 Agent（顺序即优先级）
     * @param title           缺陷标题
     * @param description     缺陷描述
     * @param moduleName      所属项目/模块名
     * @param fallbackAgent   候选池为空时的兜底 Agent
     */
    public static Decision pick(String configuredAgent, List<String> pool,
                                String title, String description, String moduleName,
                                String fallbackAgent) {
        List<String> candidates = distinct(pool);
        if (candidates.isEmpty() && StringUtils.hasText(fallbackAgent)) {
            candidates = List.of(fallbackAgent.trim());
        }
        if (candidates.isEmpty()) {
            return new Decision("cursor", "未配置候选 Agent，回退到默认 cursor");
        }

        String fixed = StringUtils.hasText(configuredAgent) ? configuredAgent.trim() : "";
        if (StringUtils.hasText(fixed) && !AUTO.equalsIgnoreCase(fixed)) {
            if (candidates.contains(fixed)) {
                return new Decision(fixed, "控制台指定固定 Agent：" + fixed);
            }
            return new Decision(candidates.get(0),
                    "指定 Agent " + fixed + " 不在可用候选池中，改用 " + candidates.get(0));
        }

        if (candidates.size() == 1) {
            return new Decision(candidates.get(0), "自动路由：当前可用候选池仅 " + candidates.get(0));
        }

        String text = normalize(title) + " " + normalize(description) + " " + normalize(moduleName);
        int frontend = countHits(text, FRONTEND_KEYWORDS);
        int backend = countHits(text, BACKEND_KEYWORDS);
        int analysis = countHits(text, ANALYSIS_KEYWORDS);

        String best = candidates.get(0);
        int bestScore = -1;
        String bestReason = "自动路由：无明确特征，按候选池优先级选择";
        for (String agent : candidates) {
            String lower = agent.toLowerCase(Locale.ROOT);
            int score = 0;
            String reason = "自动路由：按候选池优先级选择";
            if (lower.contains("cursor") && frontend > 0) {
                score = frontend * 3 + (backend > 0 ? backend : 0);
                reason = "自动路由：命中前端/交互特征（" + frontend + " 处），分配给 Cursor";
            } else if (lower.contains("codex") && backend > 0) {
                score = backend * 3 + (frontend > 0 ? frontend : 0);
                reason = "自动路由：命中后端/数据特征（" + backend + " 处），分配给 Codex";
            } else if ((lower.contains("dsh") || lower.contains("deepseek")) && analysis > 0) {
                score = analysis * 2;
                reason = "自动路由：命中诊断/重构特征（" + analysis + " 处），分配给 DeepSeek Harness";
            }
            if (score > bestScore) {
                bestScore = score;
                best = agent;
                bestReason = reason;
            }
        }
        return new Decision(best, bestReason);
    }

    /** 解析协调 Agent 输出的选型结果；支持 {"agent":"codex","reason":"..."} 或纯 Agent ID */
    public static Decision parseDecision(String text, List<String> pool) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        List<String> candidates = distinct(pool);
        String[] lines = text.split("\\R");
        // 第一阶段：只认 JSON 决策，避免 codex exec 日志中的 "codex" 回复标题被误判为 Agent ID
        try {
            Decision fromRoot = decisionFromJson(MAPPER.readTree(text.trim()), candidates);
            if (fromRoot != null) return fromRoot;
        } catch (Exception ignored) {
            // 整段不是纯 JSON：继续逐行提取
        }
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                try {
                    Decision fromLine = decisionFromJson(MAPPER.readTree(trimmed), candidates);
                    if (fromLine != null) return fromLine;
                } catch (Exception ignoredLine) {
                    // 继续扫描下一行
                }
            }
        }
        // 第二阶段：无 JSON 决策时才按纯 Agent ID 匹配
        for (String line : lines) {
            String token = line.trim().replaceAll("[^a-zA-Z0-9_\\-]", " ").trim().toLowerCase(Locale.ROOT);
            for (String agent : candidates) {
                if (token.equals(agent.toLowerCase(Locale.ROOT))) {
                    return new Decision(agent, "Orca 协调 Agent 选型");
                }
            }
        }
        return null;
    }

    private static Decision decisionFromJson(JsonNode root, List<String> candidates) {
        if (root == null || !root.isObject()) return null;
        String agent = root.path("agent").asText("").trim();
        String reason = root.path("reason").asText("").trim();
        if (StringUtils.hasText(agent) && (candidates.isEmpty() || candidates.contains(agent))) {
            return new Decision(agent, StringUtils.hasText(reason) ? reason : "Orca 协调 Agent 选型");
        }
        return null;
    }

    private static List<String> distinct(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                seen.add(value.trim());
            }
        }
        return new ArrayList<>(seen);
    }

    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT);
    }

    private static int countHits(String text, String keywords) {
        int hits = 0;
        for (String keyword : keywords.split("\\s+")) {
            if (!keyword.isEmpty() && text.contains(keyword)) {
                hits++;
            }
        }
        return hits;
    }
}
