package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixTaskMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Orca ADE 执行器（A 接法）：BUGFLOW 仍负责缺陷、任务与人工复核，
 * Orca 负责创建隔离 worktree、启动 Agent（Cursor/Codex/Claude Code 等）并驱动终端执行。
 *
 * 通过 orca CLI 与运行中的 Orca 运行时通信，全部命令加 --json 便于解析：
 *   orca worktree create --name ... --agent ... --setup skip --json
 *   orca terminal send --terminal <handle> --text <prompt> --enter --json
 *   orca terminal wait --terminal <handle> --for tui-idle --timeout-ms <ms> --json
 *   orca terminal read --terminal <handle> --json
 *
 * 输出统一规范化为 Cursor 兼容 JSON（subtype/result/session_id），
 * 让 AutoFixService / ChatService 的解析、自动续轮与对话落库逻辑保持复用。
 * chatId 以 "orca:" 开头，内容为 "orca:<worktreeSelector>|<terminalHandle>|<agentId>"，
 * 兼容历史两段格式；历史任务与 Cursor 会话（UUID）可区分，避免续接错会话。
 * 当配置 agent=auto 时，由 OrcaAgentRouter 按缺陷特征与 Orca 候选池动态选定执行 Agent。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrcaCliExecutor implements AiExecutor {

    public static final String CHAT_PREFIX = "orca:";
    /** 单条 --text 参数的安全上限，避免超过 Windows 命令行长度限制 */
    private static final int MAX_PROMPT_CHARS = 24000;
    private static final int MAX_OUTPUT_CHARS = 12000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AiProviderService providerService;
    private final CursorCliExecutor cursorCliExecutor;
    private final FixTaskMapper taskMapper;
    private final BugMapper bugMapper;
    private final ObjectMapper objectMapper;
    private final OrcaAgentRunner agentRunner;
    private final AgentQuotaGuard quotaGuard;

    /** 当前线程上的步骤回调 */
    private final ThreadLocal<AiStepListener> listener = new ThreadLocal<>();
    /** createChat 与 execute 之间传递本轮新建的会话；会话句柄也会由 AutoFixService 写入 fix_task.chat_id */
    private final Map<Long, Session> pending = new ConcurrentHashMap<>();

    @Override
    public String code() {
        return "orca";
    }

    @Override
    public boolean isEnabled() {
        return providerService.isEnabled("orca");
    }

    @Override
    public void listen(AiStepListener l) {
        if (l == null) {
            listener.remove();
        } else {
            listener.set(l);
        }
    }

    /** 解析任务 chatId 中的 Orca 会话句柄；非 Orca 会话返回 null */
    public static Session parseSession(String chatId) {
        if (!StringUtils.hasText(chatId) || !chatId.startsWith(CHAT_PREFIX)) {
            return null;
        }
        String body = chatId.substring(CHAT_PREFIX.length());
        int split = body.indexOf('|');
        if (split <= 0 || split >= body.length() - 1) {
            return null;
        }
        String worktree = body.substring(0, split);
        String rest = body.substring(split + 1);
        int agentSplit = rest.indexOf('|');
        if (agentSplit > 0 && agentSplit < rest.length() - 1) {
            return new Session(worktree, rest.substring(0, agentSplit), null,
                    rest.substring(agentSplit + 1));
        }
        return new Session(worktree, rest, null, null);
    }

    @Override
    public String createChat(FixTask task, Bug bug, String workspace) {
        if (!isEnabled()) {
            throw new BizException("Orca 执行器未启用，请在「系统管理 → AI Provider」启用 orca，或设置 ORCA_ENABLED=true");
        }
        step("正在准备 Orca 工作树");
        JsonNode cfg = providerService.config("orca");
        String command = requireCommand(cfg);
        long timeout = providerService.intValue(cfg, 600, "timeoutSeconds");
        String configuredAgent = providerService.text(cfg, "agent");
        List<String> pool = resolveAgentPool(command, cfg);
        String repo = providerService.text(cfg, "repo");
        String setup = providerService.text(cfg, "setup");
        String prefix = providerService.text(cfg, "worktreePrefix");

        // 返工 / 续轮：沿用已有 Orca 会话，不重复建 worktree
        Session reused = parseSession(task.getChatId());
        if (reused != null) {
            pending.put(task.getId(), reused);
            step("已沿用上一轮 Orca 会话：" + reused.terminal);
            return task.getChatId();
        }

        // 排除额度耗尽、处于冷却中的 Agent，避免再把缺陷派给已不可用账号
        pool = quotaGuard.available(pool);
        if (pool.isEmpty()) {
            throw new BizException("Orca 候选池中的 Agent 均处于额度冷却中，请稍后重试或在「系统管理 → AI Provider」补充可用候选 Agent");
        }

        String fixed = StringUtils.hasText(configuredAgent) ? configuredAgent.trim() : "";
        String title = bug == null ? null : bug.getTitle();
        String stepsText = bug == null ? null : bug.getSteps();
        String moduleName = bug == null ? null : bug.getModuleName();
        OrcaAgentRouter.Decision decision = null;
        String coordinator = providerService.text(cfg, "coordinatorAgent");
        if ((!StringUtils.hasText(fixed) || OrcaAgentRouter.AUTO.equalsIgnoreCase(fixed))
                && StringUtils.hasText(coordinator)
                && !"none".equalsIgnoreCase(coordinator.trim())
                && !"off".equalsIgnoreCase(coordinator.trim())) {
            String coordinatorCommand = providerService.text(cfg, "coordinatorCommand");
            String prompt = CodexDecisionMaker.buildPrompt(title, stepsText, moduleName, pool);
            decision = CodexDecisionMaker.decide(coordinatorCommand, prompt, pool, Math.min(timeout, 90));
            if (decision != null) {
                step("Codex 决策者已选定 Agent：" + decision.getAgent() + "（" + decision.getReason() + "）");
            } else {
                step("Codex 决策者未返回有效结果，改用规则路由");
            }
        }
        if (decision == null) {
            decision = OrcaAgentRouter.pick(configuredAgent, pool, title, stepsText, moduleName, agentName());
            step("Orca 规则路由已选定 Agent：" + decision.getAgent() + "（" + decision.getReason() + "）");
        }
        String agent = decision.getAgent();

        long displayBugId = bug == null ? (task.getBugId() == null ? task.getId() : task.getBugId())
                : (bug.getSourceBugId() == null ? bug.getId() : bug.getSourceBugId());
        String name = (StringUtils.hasText(prefix) ? prefix : "bugflow-fix")
                + "-bug" + displayBugId + "-" + System.currentTimeMillis();
        List<String> cmd = new ArrayList<>();
        cmd.add(command);
        cmd.add("worktree");
        cmd.add("create");
        cmd.add("--name");
        cmd.add(name);
        if (StringUtils.hasText(repo)) {
            cmd.add("--repo");
            cmd.add(repo.trim());
        }
        if (StringUtils.hasText(agent)) {
            cmd.add("--agent");
            cmd.add(agent.trim());
            // 显式要求终端形态：Orca 默认可能把 Cursor 等 Agent 作为 Chat 打开，导致拿不到可写 terminal handle
            cmd.add("--surface");
            cmd.add("terminal");
        }
        if (StringUtils.hasText(setup)) {
            cmd.add("--setup");
            cmd.add(setup.trim());
        }
        cmd.add("--json");
        try {
            String out = runOrca(cmd, Math.min(timeout, 120));
            JsonNode root = parseJson(out);
            step("已创建 Orca 工作树：" + name);
            String worktreeSelector = findWorktreeSelector(root);
            String worktreePath = findText(root, "worktreePath", "path", "cwd");
            String terminal = findText(root.path("result").path("outcome"), "handle", "terminalHandle", "terminal");
            if (!StringUtils.hasText(terminal)) {
                terminal = findText(root, "terminalHandle", "terminalId", "paneId");
            }
            if (!StringUtils.hasText(worktreeSelector)) {
                worktreeSelector = "name:" + name;
            }
            if (!StringUtils.hasText(terminal)) {
                terminal = launchAgentTerminal(command, agent, worktreeSelector);
            }
            if (!StringUtils.hasText(terminal) && StringUtils.hasText(worktreeSelector)) {
                List<String> listCmd = new ArrayList<>(List.of(command, "terminal", "list", "--worktree", worktreeSelector, "--json"));
                JsonNode listRoot = parseJson(runOrca(listCmd, 30));
                terminal = pickTerminalHandle(listRoot, agent);
            }
            if (!StringUtils.hasText(terminal)) {
                throw new BizException("Orca 已创建工作树 " + name + "，但未返回 Agent 终端句柄；请确认 Orca 已正常启动该 Agent（输出：" + brief(out) + "）");
            }
            String effectivePath = resolveWorktreePath(worktreePath, root, worktreeSelector, command);
            if (StringUtils.hasText(effectivePath)) {
                // 让 AutoFixService 的文件快照、变更统计和后续对话都指向 Orca 的实际工作树
                if (!effectivePath.equals(task.getWorkspace())) {
                    task.setWorkspace(effectivePath);
                    taskMapper.updateById(task);
                    step("Orca 工作目录：" + effectivePath);
                }
            }
            Session session = new Session(worktreeSelector, terminal, effectivePath, agent);
            pending.put(task.getId(), session);
            String chatId = session.toChatId();
            log.info("已创建 Orca 会话 taskId={} worktree={} terminal={} path={} chatIdLen={}",
                    task.getId(), worktreeSelector, terminal, effectivePath, chatId.length());
            // 返回会话句柄供 AutoFixService 写入 fix_task.chat_id，保证自动续轮与后续追问都能恢复终端
            return chatId;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            throw new BizException("创建 Orca 工作树失败：" + reason
                    + "（请确认 Orca 桌面端已启动、且项目仓库已登记到 Orca 或通过 ORCA_REPO 指定）");
        }
    }

    @Override
    public String execute(FixTask task, Bug bug, String chatId) {
        if (!isEnabled()) {
            return "Orca 执行器未启用";
        }
        Session session = consumeSession(task, chatId);
        String prompt = cursorCliExecutor.buildPrompt(task, bug);
        step("正在向 Orca Agent 派发修复提示词（Agent：" + session.agentName() + "）");
        return sendAndWait(task, session, prompt, true);
    }

    @Override
    public String chat(FixTask task, String userMessage) {
        if (!isEnabled()) {
            return "Orca 执行器未启用";
        }
        Session session = parseSession(task.getChatId());
        if (session == null) {
            throw new BizException("该任务不是 Orca 会话，无法在 Orca 中续接对话");
        }
        String prompt = userMessage + "\n\n严格约束：只修改当前 Orca 工作树内的文件，"
                + "禁止执行 git commit、git push、git pull、git fetch 以及任何 Git 操作；"
                + "验证与提交上传一律由用户手动完成。"
                + cursorCliExecutor.instructionsOf(task.getBugId() == null ? null : bugModuleId(task))
                + "\n反馈要求：全程用中文，简明扼要；按「修改」「变更文件」「验证建议」三段组织，"
                + "只列关键要点，不要复述需求原文、不要贴大段代码、不要输出思考过程，总长度控制在 1200 字以内。";
        step("正在向 Orca Agent 追加修改条件");
        return sendAndWait(task, session, prompt, false);
    }

    @Override
    public String run(String prompt, String workspaceOverride, String chatId) {
        if (!isEnabled()) {
            return "Orca 执行器未启用";
        }
        Session session = parseSession(chatId);
        if (session == null) {
            // 仅在同一工作目录下的本轮内存会话中回退，避免误取其它缺陷的终端
            String normalized = StringUtils.hasText(workspaceOverride)
                    ? Path.of(workspaceOverride).toAbsolutePath().normalize().toString() : null;
            session = pending.values().stream()
                    .filter(s -> normalized != null && normalized.equals(
                            StringUtils.hasText(s.path) ? Path.of(s.path).toAbsolutePath().normalize().toString() : null))
                    .findFirst().orElse(null);
        }
        if (session == null) {
            throw new BizException("未找到 Orca 会话句柄，无法自动续轮重试（请重启后端后重新发起修复）");
        }
        step("正在 Orca 会话中续轮重试");
        FixTask retryTask = StringUtils.hasText(chatId)
                ? taskMapper.selectOne(Wrappers.<FixTask>lambdaQuery().eq(FixTask::getChatId, chatId).last("ORDER BY id DESC LIMIT 1"))
                : null;
        return sendAndWait(retryTask, session, prompt, false);
    }

    /** 读取 Orca CLI 输出：优先 UTF-8（--json），含替换字符时回退系统默认编码（中文 Windows cmd 的 GBK） */
    public static String decodeOutput(byte[] bytes) {
        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        if (!utf8.contains("\uFFFD")) {
            return utf8;
        }
        return new String(bytes, java.nio.charset.Charset.defaultCharset());
    }

    /** 供 AiProviderService.test() 复用：Windows 下对 .cmd/.bat 或无扩展名命令走 cmd /c */
    public static List<String> wrapCommand(List<String> cmd) {
        if (cmd == null || cmd.isEmpty()) {
            return cmd;
        }
        String first = cmd.get(0);
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        if (!windows || first.toLowerCase(Locale.ROOT).endsWith(".exe")) {
            return cmd;
        }
        List<String> wrapped = new ArrayList<>();
        wrapped.add("cmd.exe");
        wrapped.add("/c");
        wrapped.addAll(cmd);
        return wrapped;
    }

    /**
     * 解析 Orca CLI 路径：默认配置为 "orca"，若桌面端安装后未注册到 PATH，
     * 自动探测安装包自带的 resources/bin/orca.exe（Windows）。
     * 显式配置的绝对路径始终保持原样。
     */
    public static String resolveCommand(String configured) {
        String command = StringUtils.hasText(configured) ? configured.trim() : "orca";
        if (!"orca".equalsIgnoreCase(command) && !"orca.cmd".equalsIgnoreCase(command)) {
            return command;
        }
        if (onPath(command)) {
            return command;
        }
        List<Path> candidates = new ArrayList<>();
        String local = System.getenv("LOCALAPPDATA");
        String programFiles = System.getenv("ProgramFiles");
        if (StringUtils.hasText(local)) {
            Path bin = Path.of(local, "Programs", "Orca", "resources", "bin");
            candidates.add(bin.resolve("orca.exe"));
            candidates.add(bin.resolve("orca.cmd"));
        }
        if (StringUtils.hasText(programFiles)) {
            Path bin = Path.of(programFiles, "Orca", "resources", "bin");
            candidates.add(bin.resolve("orca.exe"));
            candidates.add(bin.resolve("orca.cmd"));
        }
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate.toString();
            }
        }
        return command;
    }

    private static boolean onPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (!StringUtils.hasText(pathEnv)) {
            return false;
        }
        for (String dir : pathEnv.split(java.io.File.pathSeparator, -1)) {
            if (!StringUtils.hasText(dir)) continue;
            try {
                if (Files.isRegularFile(Path.of(dir, command))) {
                    return true;
                }
            } catch (Exception ignored) {
                // 忽略 PATH 中的非法路径
            }
        }
        return false;
    }

    /** CLI 退出码 0 只代表命令可执行；必须解析 status JSON 才能确认 Orca 运行时真的在线 */
    public static boolean isRuntimeReady(String statusJson) {
        if (!StringUtils.hasText(statusJson)) {
            return false;
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(statusJson);
        } catch (Exception e) {
            return false;
        }
        JsonNode result = root.path("result");
        if (result.isMissingNode() || result.isNull()) {
            return root.path("ok").asBoolean(false);
        }
        boolean reachable = result.path("runtime").path("reachable").asBoolean(false);
        String state = result.path("runtime").path("state").asText("");
        boolean appRunning = result.path("app").path("running").asBoolean(false);
        return reachable || appRunning
                || "running".equalsIgnoreCase(state) || "ready".equalsIgnoreCase(state);
    }

    public static final class Session {
        private final String worktree;
        private final String terminal;
        private final String path;
        private final String agent;

        public Session(String worktree, String terminal, String path, String agent) {
            this.worktree = worktree;
            this.terminal = terminal;
            this.path = path;
            this.agent = agent;
        }

        public String getWorktree() {
            return worktree;
        }

        public String getTerminal() {
            return terminal;
        }

        public String getAgent() {
            return agent;
        }

        public String agentName() {
            return StringUtils.hasText(agent) ? agent : "cursor";
        }

        public String toChatId() {
            return CHAT_PREFIX + worktree + "|" + terminal + "|" + agentName();
        }
    }

    private Session consumeSession(FixTask task, String chatId) {
        // 保留内存会话：首轮失败后的自动续轮重试仍需使用同一终端
        Session session = pending.get(task.getId());
        if (session != null) {
            return session;
        }
        session = parseSession(chatId);
        if (session != null) {
            return session;
        }
        createChat(task, null, task.getWorkspace());
        return pending.remove(task.getId());
    }

    private String sendAndWait(FixTask task, Session session, String prompt, boolean initial) {
        JsonNode cfg = providerService.config("orca");
        String command = requireCommand(cfg);
        long timeout = providerService.intValue(cfg, 600, "timeoutSeconds");
        List<String> pool = quotaGuard.available(resolveAgentPool(command, cfg));
        if (pool.isEmpty()) {
            pool = resolveAgentPool(command, cfg);
        }
        String safePrompt = truncate(prompt, MAX_PROMPT_CHARS);
        Path workspace = resolveSessionWorkspace(session, task, command);
        if (workspace == null || !Files.isDirectory(workspace)) {
            return errorResult("Orca 工作树目录不存在：" + (workspace == null ? session.path : workspace)
                    + "（请确认 Orca 工作树未被删除）");
        }
        Session current = session;
        try {
            int maxAttempts = Math.max(1, pool.size());
            for (int attempt = 0; attempt < maxAttempts; attempt++) {
                String agent = current.agentName();
                if (quotaGuard.isCooling(agent)) {
                    String next = quotaGuard.nextAvailable(agent, pool);
                    if (next == null) break;
                    step("Agent " + agent + " 处于额度冷却中，切换至 " + next);
                    current = switchAgent(current, next);
                    agent = next;
                }
                step(initial ? "正在 " + agent + " 无头执行修复（Orca 工作树内）"
                        : "正在 " + agent + " 无头执行本轮回复（Orca 工作树内）");
                OrcaAgentRunner.Result result = agentRunner.run(agent, safePrompt, workspace, listener.get(), timeout);
                if (result.output != null && result.output.contains("暂不支持无头执行")) {
                    return sendAndWaitTerminal(session, prompt, initial, command, timeout);
                }
                if (result.quotaExhausted) {
                    quotaGuard.markExhausted(agent);
                    step("检测到 " + agent + " 额度/积分不足或触发限流，已标记冷却");
                    String next = quotaGuard.nextAvailable(agent, pool);
                    if (next == null) {
                        return quotaErrorResult(agent, result.errorMessage);
                    }
                    step("自动切换至 " + next + " 在 Orca 工作树中继续修复");
                    current = switchAgent(current, next);
                    persistChatId(task, current);
                    continue;
                }
                ObjectNode node = parseObject(result.output);
                if (node == null) {
                    node = objectMapper.createObjectNode();
                    node.put("subtype", result.success ? "success" : "error");
                    node.put("is_error", !result.success);
                    node.put("result", result.output == null ? "" : result.output);
                }
                if (!result.success && StringUtils.hasText(result.errorMessage)) {
                    node.put("error", result.errorMessage);
                }
                if (StringUtils.hasText(result.changedFiles) && !node.has("changedFiles")) {
                    node.put("changedFiles", result.changedFiles);
                }
                node.put("quotaExhausted", false);
                node.put("session_id", current.toChatId());
                persistChatId(task, current);
                return serializeNode(node);
            }
            return quotaErrorResult(current.agentName(), "Orca 候选池中没有可用的 Agent，额度冷却中");
        } catch (BizException e) {
            return errorResult(e.getMessage());
        } catch (Exception e) {
            return errorResult("调用 Orca Agent 失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private Path resolveSessionWorkspace(Session session, FixTask task, String command) {
        String candidate = StringUtils.hasText(session.path) ? session.path
                : (task == null ? null : task.getWorkspace());
        if (StringUtils.hasText(candidate) && Files.isDirectory(Path.of(candidate))) {
            return Path.of(candidate).toAbsolutePath().normalize();
        }
        try {
            String out = runOrca(new ArrayList<>(List.of(command, "worktree", "show",
                    "--worktree", session.worktree, "--json")), 30);
            String path = findText(parseJson(out), "worktreePath", "path", "cwd");
            if (StringUtils.hasText(path) && Files.isDirectory(Path.of(path))) {
                return Path.of(path).toAbsolutePath().normalize();
            }
        } catch (Exception e) {
            log.debug("按 Orca 会话查询工作树路径失败 selector={} reason={}", session.worktree, e.getMessage());
        }
        return candidate == null ? null : Path.of(candidate).toAbsolutePath().normalize();
    }

    private Session switchAgent(Session session, String agent) {
        Session switched = new Session(session.worktree, session.terminal, session.path, agent);
        pending.replaceAll((k, v) -> v == session ? switched : v);
        return switched;
    }

    private void persistChatId(FixTask task, Session session) {
        String chatId = session.toChatId();
        FixTask target = task;
        if (target == null) {
            target = taskMapper.selectOne(Wrappers.<FixTask>lambdaQuery()
                    .likeRight(FixTask::getChatId, CHAT_PREFIX + session.worktree + "|")
                    .last("ORDER BY id DESC LIMIT 1"));
        }
        if (target != null && !chatId.equals(target.getChatId())) {
            target.setChatId(chatId);
            taskMapper.updateById(target);
        }
    }

    private String quotaErrorResult(String agent, String detail) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("subtype", "error");
        node.put("is_error", true);
        node.put("quotaExhausted", true);
        node.put("result", "Agent " + agent + " 额度不足或触发限流，且 Orca 候选池中无其他可用 Agent；"
                + "请补充候选 Agent 或稍后重试");
        node.put("error", StringUtils.hasText(detail) ? detail
                : "Agent " + agent + " 额度不足或触发限流，且 Orca 候选池中无其他可用 Agent");
        return serializeNode(node);
    }

    private ObjectNode parseObject(String json) {
        if (!StringUtils.hasText(json)) return null;
        try {
            JsonNode node = objectMapper.readTree(json);
            return node instanceof ObjectNode ? (ObjectNode) node : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String serializeNode(ObjectNode node) {
        JsonNode result = node.get("result");
        if (result != null && result.isTextual()) {
            node.put("result", truncate(result.asText(), MAX_OUTPUT_CHARS));
        }
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return errorResult("Orca Agent 结果序列化失败");
        }
    }

    /** 仅在候选 Agent 不支持无头执行时回退到 Orca 终端 TUI 驱动 */
    private String sendAndWaitTerminal(Session session, String prompt, boolean initial,
                                       String command, long timeout) {
        String safePrompt = truncate(sanitizePrompt(prompt), MAX_PROMPT_CHARS);
        try {
            List<String> send = new ArrayList<>();
            send.add(command);
            send.add("terminal");
            send.add("send");
            send.add("--terminal");
            send.add(session.terminal);
            send.add("--text");
            send.add(safePrompt);
            send.add("--enter");
            send.add("--wait-submit");
            send.add("30");
            send.add("--json");
            step(initial ? "正在等待 Orca Agent 完成修复" : "正在等待 Orca Agent 完成本轮回复");
            runOrca(send, Math.min(timeout, 120));

            List<String> wait = new ArrayList<>();
            wait.add(command);
            wait.add("terminal");
            wait.add("wait");
            wait.add("--terminal");
            wait.add(session.terminal);
            wait.add("--for");
            wait.add("tui-idle");
            wait.add("--timeout-ms");
            wait.add(String.valueOf(timeout * 1000));
            wait.add("--json");
            String waitOut;
            try {
                waitOut = runOrca(wait, timeout + 30);
            } catch (BizException waitError) {
                log.warn("Orca 等待 Agent 空闲超时 terminal={} reason={}", session.terminal, waitError.getMessage());
                waitOut = waitError.getMessage() == null ? "" : waitError.getMessage();
            }

            List<String> read = new ArrayList<>(List.of(command, "terminal", "read", "--terminal", session.terminal, "--json"));
            String readOut = runOrca(read, 60);
            String text = cleanTerminalOutput(extractTerminalText(readOut));
            if (!StringUtils.hasText(text)) {
                text = waitOut;
            }
            boolean waitTimedOut = waitOut != null
                    && (waitOut.toLowerCase(Locale.ROOT).contains("timeout")
                    || waitOut.toLowerCase(Locale.ROOT).contains("timed out"));
            ObjectNode node = objectMapper.createObjectNode();
            node.put("subtype", waitTimedOut ? "error" : "success");
            node.put("is_error", waitTimedOut);
            node.put("result", truncate(text, MAX_OUTPUT_CHARS));
            node.put("session_id", session.toChatId());
            node.put("changedFiles", "");
            if (waitTimedOut) {
                node.put("error", "Orca Agent 等待超时（" + timeout + " 秒），请检查 Orca 终端状态后继续修复");
            }
            return serializeNode(node);
        } catch (BizException e) {
            return errorResult(e.getMessage());
        } catch (Exception e) {
            return errorResult("调用 Orca CLI 失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    /** 过滤 Orca 终端 TUI 启动画面、输入回显与路径行，避免把界面快照当修复结论落库 */
    public static String cleanTerminalOutput(String text) {
        if (!StringUtils.hasText(text)) return "";
        List<String> kept = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String s = line.replaceAll("\\x1B\\[[0-9;?]*[ -/]*[@-~]", "").trim();
            if (s.isEmpty()) continue;
            String lower = s.toLowerCase(Locale.ROOT);
            if (lower.startsWith("cursor agent") || lower.matches("v\\d+\\.\\d+\\.\\d+.*")
                    || lower.startsWith("tip: cursor cli") || lower.startsWith("→ [pasted text")
                    || lower.startsWith("→ ") || lower.startsWith("composer ")
                    || lower.contains("run everything") || lower.contains("plan, search, build anything")
                    || lower.contains("bugflow-fix-") && lower.contains("·")) {
                continue;
            }
            kept.add(s);
        }
        return String.join("\n", kept).trim();
    }

    /**
     * 清洗发送给 Orca CLI 的提示词。
     * Windows 下 Java ProcessBuilder 会把参数中的双引号转义为 \" 传给 orca.exe，
     * 而 Orca 1.4.326 的 CLI 参数解析不兼容该转义：禅道富文本里的
     * style="font-size: 13px" 会让 --text 在引号处截断，剩余 13px>... 被当成新命令，
     * 报 invalid_argument / Unknown command。此处剔除 HTML 标签与命令行元字符，
     * 保留纯文本语义与本机截图绝对路径。
     */
    public static String sanitizePrompt(String prompt) {
        if (!StringUtils.hasText(prompt)) {
            return "";
        }
        String text = prompt.replaceAll("(?i)<img\\b[^>]*>", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|li|tr|h[1-6])>", "\n")
                .replaceAll("(?i)<p\\b[^>]*>", " ")
                .replaceAll("<[^>]*>", " ")
                .replace('"', ' ').replace('\'', ' ')
                .replace('&', ' ').replace('|', ' ').replace('<', ' ').replace('>', ' ')
                .replace('^', ' ').replace('`', ' ').replace('$', ' ').replace('%', ' ')
                .replace('!', ' ');
        return text.replace("\r", "\n")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private String errorResult(String message) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("subtype", "error");
        node.put("is_error", true);
        node.put("error", message == null ? "Orca 执行失败" : message);
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"subtype\":\"error\",\"is_error\":true,\"error\":\"Orca 执行失败\"}";
        }
    }

    private String runOrca(List<String> cmd, long timeoutSeconds) {
        List<String> wrapped = wrapCommand(cmd);
        log.info("调用 Orca CLI：{}", String.join(" ", wrapped));
        try {
            Process process = new ProcessBuilder(wrapped).redirectErrorStream(true).start();
            String output = decodeOutput(process.getInputStream().readAllBytes());
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BizException("Orca CLI 执行超时（" + timeoutSeconds + " 秒）：" + brief(cmd.get(0) + " " + cmd.get(1)));
            }
            if (process.exitValue() != 0) {
                throw new BizException("Orca CLI 返回错误：" + brief(output));
            }
            return output;
        } catch (IOException e) {
            throw new BizException("无法执行 Orca CLI（" + cmd.get(0) + "）：" + e.getMessage()
                    + "（请确认已安装 Orca 桌面端，或通过 ORCA_COMMAND 配置 orca.exe 完整路径）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("Orca CLI 执行被中断");
        }
    }

    private static JsonNode parseJson(String output) {
        if (!StringUtils.hasText(output)) {
            return null;
        }
        try {
            return MAPPER.readTree(output);
        } catch (Exception ignored) {
            for (String line : output.split("\\R")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("{")) continue;
                try {
                    JsonNode node = MAPPER.readTree(trimmed);
                    if (node != null && node.isObject()) return node;
                } catch (Exception ignoredLine) {
                    // 继续找下一行 JSON
                }
            }
        }
        return null;
    }

    private String findWorktreeSelector(JsonNode root) {
        String id = findText(root, "worktreeId", "worktree_id");
        if (!StringUtils.hasText(id)) {
            JsonNode worktree = findObject(root, "worktree");
            if (worktree != null) {
                id = findText(worktree, "id", "worktreeId");
            }
        }
        // 不用顶层 id：那是 CLI 请求 ID，不是 worktree 选择器
        return StringUtils.hasText(id) ? "id:" + id.trim() : null;
    }

    /** 从 terminal list --json 中优先挑选 Agent 终端，避免误选默认 PowerShell 终端 */
    private String pickTerminalHandle(JsonNode root, String agent) {
        if (root == null) return null;
        JsonNode terminals = root.path("result").path("terminals");
        if (!terminals.isArray()) {
            return findText(root, "terminalHandle", "terminal", "handle", "terminalId", "paneId");
        }
        String fallback = null;
        String keyword = StringUtils.hasText(agent) ? agent.trim().toLowerCase(Locale.ROOT) : "cursor";
        for (JsonNode t : terminals) {
            String handle = findText(t, "handle", "terminalHandle", "terminalId");
            if (!StringUtils.hasText(handle)) continue;
            if (fallback == null) fallback = handle;
            String title = t.path("title").asText("").toLowerCase(Locale.ROOT);
            if (title.contains(keyword) || title.contains("codex") || title.contains("claude")
                    || title.contains("agent")) {
                return handle;
            }
        }
        return fallback;
    }

    /** 工作树已存在但缺少 Agent 终端时，主动按终端形态启动 Agent 并取回 handle */
    private String launchAgentTerminal(String command, String agent, String worktreeSelector) {
        String effectiveAgent = StringUtils.hasText(agent) ? agent.trim() : "cursor";
        List<String> cmd = new ArrayList<>(List.of(command, "agent", "launch",
                "--agent", effectiveAgent, "--worktree", worktreeSelector,
                "--surface", "terminal", "--json"));
        JsonNode root = parseJson(runOrca(cmd, 120));
        String handle = findText(root.path("result").path("outcome"), "handle", "terminalHandle", "terminal");
        if (StringUtils.hasText(handle)) {
            step("已在 Orca 中启动 " + effectiveAgent + " 终端：" + handle);
        }
        return handle;
    }

    private static JsonNode findObject(JsonNode node, String name) {
        if (node == null) return null;
        if (node.isObject()) {
            JsonNode value = node.get(name);
            if (value != null && value.isObject()) return value;
            for (JsonNode child : node) {
                JsonNode found = findObject(child, name);
                if (found != null) return found;
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                JsonNode found = findObject(child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String findText(JsonNode node, String... names) {
        if (node == null) return null;
        if (node.isObject()) {
            for (String name : names) {
                JsonNode value = node.get(name);
                if (value != null && value.isTextual() && StringUtils.hasText(value.asText())) {
                    return value.asText().trim();
                }
            }
            for (JsonNode child : node) {
                String found = findText(child, names);
                if (found != null) return found;
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String found = findText(child, names);
                if (found != null) return found;
            }
        }
        return null;
    }

    private String resolveWorktreePath(String candidate, JsonNode root, String selector, String command) {
        if (StringUtils.hasText(candidate) && Files.isDirectory(Path.of(candidate))) {
            return Path.of(candidate).toAbsolutePath().normalize().toString();
        }
        try {
            String out = runOrca(new ArrayList<>(List.of(command, "worktree", "show", "--worktree", selector, "--json")), 30);
            String path = findText(parseJson(out), "worktreePath", "path", "cwd");
            if (StringUtils.hasText(path) && Files.isDirectory(Path.of(path))) {
                return Path.of(path).toAbsolutePath().normalize().toString();
            }
        } catch (Exception e) {
            log.debug("查询 Orca 工作树路径失败 selector={} reason={}", selector, e.getMessage());
        }
        return null;
    }

    static String extractTerminalText(String readOut) {
        if (!StringUtils.hasText(readOut)) return "";
        JsonNode root = parseJson(readOut);
        if (root != null) {
            String text = findText(root, "text", "output", "content", "screen", "data");
            if (StringUtils.hasText(text)) return text;
            // Orca 1.4.x: terminal read --json 把输出行放在 result.terminal.tail 数组
            JsonNode terminal = findObject(root, "terminal");
            if (terminal != null && terminal.path("tail").isArray()) {
                StringBuilder sb = new StringBuilder();
                for (JsonNode line : terminal.path("tail")) {
                    if (!line.isTextual()) continue;
                    if (sb.length() >= MAX_OUTPUT_CHARS * 2) break;
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(line.asText());
                }
                if (sb.length() > 0) return sb.toString();
            }
        }
        return readOut;
    }

    private String requireCommand(JsonNode cfg) {
        String command = providerService.text(cfg, "command");
        if (!StringUtils.hasText(command)) {
            throw new BizException("未配置 Orca 命令，请在「系统管理 → AI Provider → orca」配置 command 或设置 ORCA_COMMAND");
        }
        return resolveCommand(command);
    }

    private String agentName() {
        String agent = providerService.text(providerService.config("orca"), "agent");
        return StringUtils.hasText(agent) && !OrcaAgentRouter.AUTO.equalsIgnoreCase(agent.trim())
                ? agent.trim() : "cursor";
    }

    /**
     * 构造 Orca 实际可用的 Agent 候选池：
     * 优先取控制台配置的 agentPool 与 orca agent installed --json 的交集（保持配置顺序即优先级），
     * 查询失败时沿用配置池，未配置池时直接使用 Orca 已安装列表。
     */
    private List<String> resolveAgentPool(String command, JsonNode cfg) {
        List<String> configured = OrcaAgentRouter.parsePool(cfg);
        List<String> installed = new ArrayList<>();
        try {
            String out = runOrca(new ArrayList<>(List.of(command, "agent", "installed", "--json")), 30);
            installed = OrcaAgentRouter.parseInstalledAgents(out);
        } catch (Exception e) {
            log.debug("读取 Orca 已安装 Agent 列表失败，回退到配置候选池：{}", e.getMessage());
        }
        if (configured.isEmpty()) {
            return installed;
        }
        if (installed.isEmpty()) {
            return configured;
        }
        List<String> usable = new ArrayList<>();
        for (String id : configured) {
            if (installed.contains(id)) {
                usable.add(id);
            }
        }
        return usable.isEmpty() ? configured : usable;
    }

    private Long bugModuleId(FixTask task) {
        if (task == null || task.getBugId() == null) return null;
        try {
            Bug bug = bugMapper.selectById(task.getBugId());
            return bug == null ? null : bug.getModuleId();
        } catch (Exception e) {
            log.debug("读取缺陷所属项目失败 bugId={} reason={}", task.getBugId(), e.getMessage());
            return null;
        }
    }

    private void step(String message) {
        AiStepListener l = listener.get();
        if (l != null) {
            l.accept(message);
        }
    }

    private String brief(String text) {
        if (text == null) return "";
        String compact = text.replaceAll("\\s+", " ").trim();
        return compact.length() <= 500 ? compact : compact.substring(0, 500) + "...";
    }

    private String truncate(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max) + "\n...（已截断）";
    }
}
