package cn.bugflow.task.service;

import cn.bugflow.framework.auth.LoginUser;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.AiProviderSaveRequest;
import cn.bugflow.task.entity.AiProvider;
import cn.bugflow.task.mapper.AiProviderMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * AI Provider 控制台服务。
 * 配置保存在共享数据库，页面保存后下一次执行即刻生效，无需重启后端；
 * 涉及本机路径的字段（pythonPath / bridgeScript / command / localPath / timeoutSeconds）
 * 优先采用当前电脑后端的环境变量，避免同事之间互相覆盖本机路径。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiProviderService {

    private final AiProviderMapper providerMapper;
    private final ObjectMapper objectMapper;

    @Value("${ai.cursor.enabled:true}")
    private boolean defaultCursorEnabled;
    @Value("${ai.cursor.command:agent}")
    private String defaultCommand;
    @Value("${ai.cursor.timeout-seconds:600}")
    private long defaultTimeoutSeconds;
    @Value("${ai.cursor.local-path:}")
    private String defaultLocalPath;
    @Value("${ai.cursor.bridge-script:}")
    private String defaultBridgeScript;
    @Value("${ai.cursor.python:python}")
    private String defaultPython;
    @Value("${ai.cursor.model:composer-2.5}")
    private String defaultModel;
    @Value("${ai.orca.command:orca}")
    private String defaultOrcaCommand;
    @Value("${ai.orca.agent:auto}")
    private String defaultOrcaAgent;
    @Value("${ai.orca.agent-pool:cursor}")
    private String defaultOrcaAgentPool;
    @Value("${ai.orca.coordinator-agent:codex}")
    private String defaultOrcaCoordinatorAgent;
    @Value("${ai.orca.coordinator-command:}")
    private String defaultOrcaCoordinatorCommand;
    @Value("${ai.orca.worktree-prefix:bugflow-fix}")
    private String defaultOrcaWorktreePrefix;
    @Value("${ai.orca.setup:skip}")
    private String defaultOrcaSetup;

    /** 列表展示：附带合并本机覆盖后的生效配置 */
    public List<AiProvider> list() {
        List<AiProvider> rows;
        try {
            rows = providerMapper.selectList(Wrappers.<AiProvider>lambdaQuery().orderByAsc(AiProvider::getSort));
        } catch (Exception e) {
            log.warn("读取 ai_provider 表失败，请确认已执行 sql/patch_ai_console.sql：{}", e.getMessage());
            return List.of();
        }
        rows.forEach(this::fillEffective);
        return rows;
    }

    /** 按编码获取 Provider；表不存在或记录不存在时返回 null，由调用方回退环境变量默认值 */
    public AiProvider get(String code) {
        if (!StringUtils.hasText(code)) {
            return null;
        }
        try {
            AiProvider row = providerMapper.selectOne(Wrappers.<AiProvider>lambdaQuery()
                    .eq(AiProvider::getCode, code).last("limit 1"));
            if (row != null) {
                fillEffective(row);
            }
            return row;
        } catch (Exception e) {
            log.debug("读取 AI Provider {} 失败：{}", code, e.getMessage());
            return null;
        }
    }

    public boolean isEnabled(String code) {
        if ("cursor".equalsIgnoreCase(code)) {
            AiProvider cursor = get("cursor");
            if (cursor == null) {
                return defaultCursorEnabled;
            }
            String env = System.getenv("CURSOR_ENABLED");
            if (StringUtils.hasText(env)) {
                return Boolean.parseBoolean(env.trim());
            }
            return Boolean.TRUE.equals(cursor.getEnabled()) || "1".equals(String.valueOf(cursor.getEnabled()));
        }
        if ("orca".equalsIgnoreCase(code)) {
            AiProvider orca = get("orca");
            String env = System.getenv("ORCA_ENABLED");
            if (StringUtils.hasText(env)) {
                return Boolean.parseBoolean(env.trim());
            }
            return orca != null && (Boolean.TRUE.equals(orca.getEnabled()) || Integer.valueOf(1).equals(orca.getEnabled()));
        }
        AiProvider provider = get(code);
        return provider != null && (Boolean.TRUE.equals(provider.getEnabled()) || Integer.valueOf(1).equals(provider.getEnabled()));
    }

    /** 失败后自动续轮重试次数，默认 1 次，最多 3 次；Cursor 可见 */
    public int autoRetryMax() {
        JsonNode config = config("cursor");
        int value = intValue(config, 1, "autoRetryMax", "auto_retry_max");
        return Math.max(0, Math.min(3, value));
    }

    /** 获取合并本机覆盖后的配置树，DB 不可用时回退内置默认 */
    public JsonNode config(String code) {
        AiProvider provider = get(code);
        if (provider != null && StringUtils.hasText(provider.getEffectiveConfigJson())) {
            try {
                return objectMapper.readTree(provider.getEffectiveConfigJson());
            } catch (Exception ignored) {
                // 配置 JSON 非法时回退默认值
            }
        }
        ObjectNode fallback = objectMapper.createObjectNode();
        if ("cursor".equalsIgnoreCase(code)) {
            fallback.put("model", defaultModel);
            fallback.put("pythonPath", defaultPython);
            fallback.put("bridgeScript", defaultBridgeScript);
            fallback.put("command", defaultCommand);
            fallback.put("localPath", defaultLocalPath);
            fallback.put("timeoutSeconds", defaultTimeoutSeconds);
            fallback.put("autoRetryMax", 1);
        }
        return fallback;
    }

    public String text(JsonNode node, String... names) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && !value.isNull() && value.isTextual() && StringUtils.hasText(value.asText())) {
                return value.asText().trim();
            }
        }
        return null;
    }

    public int intValue(JsonNode node, int defaultValue, String... names) {
        if (node == null || !node.isObject()) {
            return defaultValue;
        }
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && !value.isNull() && value.isNumber()) {
                return value.asInt();
            }
            if (value != null && value.isTextual() && value.asText().trim().matches("-?\\d+")) {
                return Integer.parseInt(value.asText().trim());
            }
        }
        return defaultValue;
    }

    /** 保存配置与启停：管理员或项目负责人可操作，保存后即刻生效 */
    public AiProvider save(Long id, AiProviderSaveRequest req) {
        LoginUser me = UserContext.get();
        if (me == null || !("admin".equals(me.getRole()) || "manager".equals(me.getRole()))) {
            throw new BizException(403, "只有管理员或项目负责人可以修改 AI Provider 配置");
        }
        AiProvider provider = providerMapper.selectById(id);
        if (provider == null) {
            throw new BizException(404, "AI Provider 不存在，请先执行 sql/patch_ai_console.sql");
        }
        if (req == null) {
            return provider;
        }
        if (req.getEnabled() != null) {
            provider.setEnabled(req.getEnabled() ? 1 : 0);
        }
        if (req.getConfigJson() != null) {
            String trimmed = req.getConfigJson().trim();
            if (!trimmed.isEmpty()) {
                try {
                    JsonNode parsed = objectMapper.readTree(trimmed);
                    if (parsed == null || !parsed.isObject()) {
                        throw new BizException(400, "配置必须是 JSON 对象，例如：{\"model\":\"composer-2.5\"}");
                    }
                } catch (BizException e) {
                    throw e;
                } catch (Exception e) {
                    throw new BizException(400, "配置 JSON 格式不正确：" + e.getMessage());
                }
            }
            provider.setConfigJson(trimmed.isEmpty() ? null : trimmed);
        }
        providerMapper.updateById(provider);
        return get(provider.getCode());
    }

    /** 检测当前 Provider 的关键本机依赖是否存在，供控制台自检 */
    public Map<String, Object> test(Long id) {
        AiProvider provider = null;
        try {
            AiProvider byId = providerMapper.selectById(id);
            if (byId != null) {
                fillEffective(byId);
                provider = byId;
            }
        } catch (Exception ignored) {
            // 表不存在时下面统一返回提示
        }
        Map<String, Object> result = new LinkedHashMap<>();
        if (provider == null) {
            result.put("ok", false);
            result.put("message", "Provider 不存在，请先执行 sql/patch_ai_console.sql");
            return result;
        }
        result.put("code", provider.getCode());
        result.put("enabled", isEnabled(provider.getCode()));
        JsonNode cfg = config(provider.getCode());
        if ("cursor".equalsIgnoreCase(provider.getCode())) {
            String bridge = text(cfg, "bridgeScript", "bridge_script");
            String python = text(cfg, "pythonPath", "python_path", "python");
            if (StringUtils.hasText(bridge)) {
                boolean ok = Files.isRegularFile(Path.of(bridge));
                result.put("ok", ok);
                result.put("message", ok
                        ? "bridge 脚本可用，模型：" + text(cfg, "model") + "，自动重试：" + autoRetryMax() + " 次"
                        : "bridge 脚本不存在：" + bridge);
            } else {
                result.put("ok", true);
                result.put("message", "直连模式，命令：" + text(cfg, "command", "python") + "，模型：" + text(cfg, "model"));
            }
            result.put("pythonPath", python);
            result.put("bridgeScript", bridge);
        } else if ("orca".equalsIgnoreCase(provider.getCode())) {
            String command = OrcaCliExecutor.resolveCommand(text(cfg, "command"));
            String agent = text(cfg, "agent");
            String repo = text(cfg, "repo");
            result.put("command", command);
            result.put("agent", agent);
            result.put("repo", repo);
            result.put("ok", false);
            result.put("message", "未检测到 Orca 运行时");
            try {
                java.util.List<String> cmd = new java.util.ArrayList<>();
                cmd.add(command);
                cmd.add("status");
                cmd.add("--json");
                Process process = new ProcessBuilder(OrcaCliExecutor.wrapCommand(cmd))
                        .redirectErrorStream(true).start();
                String out = OrcaCliExecutor.decodeOutput(process.getInputStream().readAllBytes()).trim();
                boolean finished = process.waitFor(20, TimeUnit.SECONDS);
                if (!finished) {
                    process.destroyForcibly();
                    result.put("message", "orca status 超时（20 秒），请确认 Orca 桌面应用已启动");
                } else if (process.exitValue() != 0) {
                    result.put("message", "orca status 返回错误：" + truncateForTest(out));
                } else if (!OrcaCliExecutor.isRuntimeReady(out)) {
                    result.put("message", "已找到 Orca CLI，但 Orca 运行时未启动；请双击桌面 Orca 图标启动应用（或运行 orca open / orca serve）后再检测");
                } else {
                    result.put("ok", true);
                    List<String> agentPool = cn.bugflow.task.service.OrcaAgentRouter.parsePool(cfg);
                    String coordinator = text(cfg, "coordinatorAgent");
                    String decisionMode = StringUtils.hasText(coordinator)
                            && !"none".equalsIgnoreCase(coordinator.trim())
                            && !"off".equalsIgnoreCase(coordinator.trim())
                            ? coordinator.trim() + " 决策" : "规则路由";
                    String routing = "auto".equalsIgnoreCase(agent == null ? "" : agent.trim())
                            ? "自动路由（候选：" + (agentPool.isEmpty() ? "Orca 已安装 Agent" : String.join("/", agentPool)) + "）"
                            : "固定 Agent：" + agent;
                    result.put("message", "Orca 运行时可用（" + decisionMode + "，" + routing + "，仓库："
                            + (repo == null ? "未指定，使用当前 worktree" : repo) + "）");
                }
            } catch (Exception e) {
                result.put("message", "无法执行 orca status：" + e.getMessage()
                        + "（请确认已安装 Orca 桌面端，或通过 ORCA_COMMAND 配置 orca.exe 完整路径）");
            }
        } else {
            result.put("ok", isEnabled(provider.getCode()));
            result.put("message", isEnabled(provider.getCode()) ? "已启用" : "未启用");
        }
        return result;
    }

    private String truncateForTest(String text) {
        if (text == null) return "";
        return text.length() <= 400 ? text : text.substring(0, 400) + "...";
    }

    /** 合并本机环境变量覆盖；返回是否发生覆盖 */
    private void fillEffective(AiProvider provider) {
        ObjectNode node;
        try {
            JsonNode parsed = StringUtils.hasText(provider.getConfigJson())
                    ? objectMapper.readTree(provider.getConfigJson()) : null;
            node = parsed != null && parsed.isObject() ? (ObjectNode) parsed.deepCopy()
                    : objectMapper.createObjectNode();
        } catch (Exception e) {
            node = objectMapper.createObjectNode();
        }
        boolean overridden = false;
        if ("cursor".equalsIgnoreCase(provider.getCode())) {
            overridden |= override(node, "model", env("CURSOR_MODEL"), defaultModel);
            overridden |= override(node, "bridgeScript", env("CURSOR_BRIDGE_SCRIPT"), defaultBridgeScript);
            overridden |= override(node, "pythonPath", env("CURSOR_PYTHON"), defaultPython);
            overridden |= override(node, "command", env("CURSOR_COMMAND"), defaultCommand);
            overridden |= override(node, "localPath", env("BUGFLOW_LOCAL_PATH"), defaultLocalPath);
            overridden |= override(node, "timeoutSeconds", env("CURSOR_TIMEOUT"), String.valueOf(defaultTimeoutSeconds));
        } else if ("codex".equalsIgnoreCase(provider.getCode())) {
            overridden |= override(node, "command", env("CODEX_COMMAND"), null);
            overridden |= override(node, "timeoutSeconds", env("CODEX_TIMEOUT"), null);
            overridden |= override(node, "sandbox", env("CODEX_SANDBOX"), null);
        } else if ("orca".equalsIgnoreCase(provider.getCode())) {
            overridden |= override(node, "command", env("ORCA_COMMAND"), defaultOrcaCommand);
            overridden |= override(node, "agent", env("ORCA_AGENT"), defaultOrcaAgent);
            overridden |= override(node, "repo", env("ORCA_REPO"), null);
            overridden |= override(node, "worktreePrefix", env("ORCA_WORKTREE_PREFIX"), defaultOrcaWorktreePrefix);
            overridden |= override(node, "setup", env("ORCA_SETUP"), defaultOrcaSetup);
            overridden |= override(node, "timeoutSeconds", env("ORCA_TIMEOUT"), null);
            overridden |= applyAgentPool(node, env("ORCA_AGENT_POOL"), defaultOrcaAgentPool);
            overridden |= override(node, "coordinatorAgent", env("ORCA_COORDINATOR_AGENT"), defaultOrcaCoordinatorAgent);
            overridden |= override(node, "coordinatorCommand", env("ORCA_COORDINATOR_COMMAND"), defaultOrcaCoordinatorCommand);
            overridden |= override(node, "cursorCommand", env("ORCA_CURSOR_COMMAND"), null);
            overridden |= override(node, "codexCommand", env("ORCA_CODEX_COMMAND"), null);
        }
        try {
            provider.setEffectiveConfigJson(objectMapper.writeValueAsString(node));
        } catch (Exception e) {
            provider.setEffectiveConfigJson(provider.getConfigJson());
        }
        provider.setEffectiveSource(overridden ? "env" : "db");
    }

    /** 把逗号分隔的 Agent 候选池配置写入 JSON 数组；留空表示不限制，使用 Orca 已安装列表 */
    private boolean applyAgentPool(ObjectNode node, String envValue, String defaultValue) {
        boolean fromEnv = StringUtils.hasText(envValue);
        // 控制台已显式配置候选池时，环境变量未设置则不覆盖数据库配置
        if (!fromEnv && node.has("agentPool")) {
            return false;
        }
        String value = fromEnv ? envValue.trim() : defaultValue;
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        if (StringUtils.hasText(value)) {
            for (String part : value.split("[,，\\s]+")) {
                if (StringUtils.hasText(part.trim())) {
                    ids.add(part.trim());
                }
            }
        }
        com.fasterxml.jackson.databind.node.ArrayNode pool = objectMapper.createArrayNode();
        ids.forEach(pool::add);
        node.set("agentPool", pool);
        return StringUtils.hasText(envValue);
    }

    private boolean override(ObjectNode node, String key, String envValue, String defaultValue) {
        String value = StringUtils.hasText(envValue) ? envValue.trim() : defaultValue;
        if (!StringUtils.hasText(value)) {
            return false;
        }
        if (value.matches("-?\\d+")) {
            node.put(key, Integer.parseInt(value));
        } else {
            node.put(key, value);
        }
        return StringUtils.hasText(envValue);
    }

    private String env(String name) {
        return System.getenv(name);
    }
}
