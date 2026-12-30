package cn.bugflow.task.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrcaExecutorTest {

    @Test
    void parseSessionDistinguishesOrcaAndCursorChatIds() {
        OrcaCliExecutor.Session session = OrcaCliExecutor.parseSession("orca:id:abc123|term-7");
        assertNotNull(session);
        assertEquals("orca:id:abc123|term-7|cursor", session.toChatId());

        assertNull(OrcaCliExecutor.parseSession("3f8a1e7c-1111-2222-3333-444455556666"));
        assertNull(OrcaCliExecutor.parseSession("orca:incomplete"));
        assertNull(OrcaCliExecutor.parseSession(null));
        assertNull(OrcaCliExecutor.parseSession(""));
    }

    @Test
    void wrapCommandKeepsExeDirectAndWrapsCmdOnWindows() {
        List<String> exe = OrcaCliExecutor.wrapCommand(new ArrayList<>(List.of("C:/Orca/orca.exe", "status", "--json")));
        assertEquals(List.of("C:/Orca/orca.exe", "status", "--json"), exe);

        List<String> cmd = OrcaCliExecutor.wrapCommand(new ArrayList<>(List.of("orca", "worktree", "create", "--json")));
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        if (windows) {
            assertEquals(List.of("cmd.exe", "/c", "orca", "worktree", "create", "--json"), cmd);
        } else {
            assertEquals(List.of("orca", "worktree", "create", "--json"), cmd);
        }
    }

    @Test
    void stepListenerCollectsStepsAndEditedFiles() {
        List<String> steps = new ArrayList<>();
        AiStepListener listener = new AiStepListener(steps::add);
        listener.accept("正在创建 Orca 工作树");
        listener.accept("  ");
        listener.edited("src/A.java");
        listener.edited("src/A.java");
        listener.edited(null);

        assertEquals(List.of("正在创建 Orca 工作树"), steps);
        assertEquals(List.of("src/A.java"), listener.editedFiles());
    }

    @Test
    void resolveCommandKeepsExplicitPath() {
        assertEquals("D:/tools/orca.exe",
                OrcaCliExecutor.resolveCommand("D:/tools/orca.exe"));
        assertTrue(OrcaCliExecutor.resolveCommand(null).toLowerCase().contains("orca"));
    }

    @Test
    void isRuntimeReadyChecksRuntimeStateNotJustExitCode() {
        String stopped = "{\"ok\":true,\"result\":{\"app\":{\"running\":false},"
                + "\"runtime\":{\"state\":\"not_running\",\"reachable\":false}}}";
        String running = "{\"ok\":true,\"result\":{\"app\":{\"running\":true},"
                + "\"runtime\":{\"state\":\"running\",\"reachable\":true}}}";
        assertFalse(OrcaCliExecutor.isRuntimeReady(stopped));
        assertTrue(OrcaCliExecutor.isRuntimeReady(running));
        assertFalse(OrcaCliExecutor.isRuntimeReady("not json"));
        assertFalse(OrcaCliExecutor.isRuntimeReady(null));
    }

    @Test
    void extractTerminalTextReadsTailArrayFromOrca14() {
        String readJson = "{\"ok\":true,\"result\":{\"terminal\":{\"handle\":\"term_1\","
                + "\"tail\":[\"已修改 A.java\",\"修复完成\"],\"nextCursor\":\"12\"}}}";
        assertEquals("已修改 A.java\n修复完成", OrcaCliExecutor.extractTerminalText(readJson));
    }

    @Test
    void parseSessionReadsAgentFromThreePartChatId() {
        OrcaCliExecutor.Session session =
                OrcaCliExecutor.parseSession("orca:id:abc123|term-7|codex");
        assertNotNull(session);
        assertEquals("id:abc123", session.getWorktree());
        assertEquals("term-7", session.getTerminal());
        assertEquals("codex", session.agentName());
        assertEquals("orca:id:abc123|term-7|codex", session.toChatId());
    }

    @Test
    void routerParsesInstalledAgentsAndPool() throws Exception {
        String installed = "{\"ok\":true,\"result\":{\"agents\":["
                + "{\"id\":\"codex\",\"default\":true},{\"id\":\"cursor\"},{\"id\":\"dsh\"}]}}";
        assertEquals(List.of("codex", "cursor", "dsh"),
                OrcaAgentRouter.parseInstalledAgents(installed));
        assertTrue(OrcaAgentRouter.parseInstalledAgents("not json").isEmpty());

        com.fasterxml.jackson.databind.JsonNode cfg = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("{\"agentPool\":[\"cursor\",\"codex\"]}");
        assertEquals(List.of("cursor", "codex"), OrcaAgentRouter.parsePool(cfg));
    }

    @Test
    void routerPicksAgentByBugFeaturesAndPool() {
        List<String> pool = List.of("cursor", "codex", "dsh");

        OrcaAgentRouter.Decision frontend = OrcaAgentRouter.pick(
                "auto", pool, "订单列表页面按钮样式错位", "Vue 表格在 Chrome 下布局错乱", "订单服务", "cursor");
        assertEquals("cursor", frontend.getAgent());

        OrcaAgentRouter.Decision backend = OrcaAgentRouter.pick(
                "auto", pool, "支付回调偶发空指针异常", "并发下 SQL 事务未回滚", "支付服务", "cursor");
        assertEquals("codex", backend.getAgent());

        OrcaAgentRouter.Decision single = OrcaAgentRouter.pick(
                "auto", List.of("cursor"), "支付接口空指针", "", "支付服务", "cursor");
        assertEquals("cursor", single.getAgent());
        assertTrue(single.getReason().contains("仅 cursor"));

        OrcaAgentRouter.Decision fixed = OrcaAgentRouter.pick(
                "cursor", pool, "支付接口空指针", "", "支付服务", "cursor");
        assertEquals("cursor", fixed.getAgent());
        assertTrue(fixed.getReason().contains("固定 Agent"));
    }

    @Test
    void routerParseDecisionAcceptsJsonAndPlainId() {
        List<String> pool = List.of("cursor", "codex", "dsh");
        OrcaAgentRouter.Decision json = OrcaAgentRouter.parseDecision(
                "{\"agent\":\"codex\",\"reason\":\"后端缺陷\"}", pool);
        assertNotNull(json);
        assertEquals("codex", json.getAgent());
        assertEquals("后端缺陷", json.getReason());

        OrcaAgentRouter.Decision plain = OrcaAgentRouter.parseDecision("cursor", pool);
        assertNotNull(plain);
        assertEquals("cursor", plain.getAgent());
        assertNull(OrcaAgentRouter.parseDecision("unknown-agent", pool));
    }

    @Test
    void parseDecisionExtractsJsonFromCodexExecLog() {
        String log = "OpenAI Codex v0.167.2\n--------\nuser\n你是路由决策者\n"
                + "codex\n{\"agent\":\"cursor\",\"reason\":\"前端样式问题\"}\n"
                + "hook: Stop\n{\"agent\":\"cursor\",\"reason\":\"前端样式问题\"}";
        OrcaAgentRouter.Decision decision = OrcaAgentRouter.parseDecision(
                log, List.of("cursor", "codex"));
        assertNotNull(decision);
        assertEquals("cursor", decision.getAgent());
        assertEquals("前端样式问题", decision.getReason());
    }

    @Test
    void codexDecisionPromptContainsBugContextAndCandidatePool() {
        String prompt = CodexDecisionMaker.buildPrompt(
                "订单列表按钮样式错位", "Vue 页面布局异常", "订单服务", List.of("cursor", "codex"));
        assertTrue(prompt.contains("cursor、codex"));
        assertTrue(prompt.contains("订单列表按钮样式错位"));
        assertTrue(prompt.contains("Vue 页面布局异常"));
        assertTrue(prompt.contains("订单服务"));
        assertTrue(prompt.contains("不修改任何文件"));
    }

    @Test
    void sanitizePromptStripsHtmlAndShellMetacharacters() {
        String richText = "<p>[步骤]</p><p><span style=\"font-size: 13px\">"
                + "<strong>外部标准管理</strong>流程图只显示页面的一半</span></p>"
                + "<p><img src=\"/api/files/zentao/zentao-58511.png\" alt=\"/api/files/zentao/zentao-58511.png\" /></p>"
                + "本机截图绝对路径：F:/BUGFLOW/uploads/zentao/zentao-58511.png";
        String clean = OrcaCliExecutor.sanitizePrompt(richText);
        assertFalse(clean.contains("\""));
        assertFalse(clean.contains("'"));
        assertFalse(clean.contains("<"));
        assertFalse(clean.contains(">"));
        assertFalse(clean.contains("|"));
        assertFalse(clean.contains("&"));
        assertTrue(clean.contains("外部标准管理"));
        assertTrue(clean.contains("流程图只显示页面的一半"));
        assertTrue(clean.contains("F:/BUGFLOW/uploads/zentao/zentao-58511.png"));
    }

    @Test
    void parseSessionPreservesLongOrcaWorktreeHandle() {
        String chatId = "orca:id:81d30507-5401-4738-aec6-185ee7437a56::"
                + "C:/Users/Administrator/orca/workspaces/BUGFLOW/bugflow-fix-bug38012-1798527896542"
                + "|term_47ef7e5a-3671-4b4a-b88a-d7262937c96a|cursor";
        OrcaCliExecutor.Session session = OrcaCliExecutor.parseSession(chatId);
        assertNotNull(session);
        assertEquals("term_47ef7e5a-3671-4b4a-b88a-d7262937c96a", session.getTerminal());
        assertEquals("cursor", session.agentName());
        assertEquals(chatId, session.toChatId());
        assertTrue(chatId.length() > 64);
        assertTrue(chatId.length() <= 512);
    }

    @Test
    void cleanTerminalOutputRemovesTuiBootScreenButKeepsAgentAnswer() {
        String tui = "  Cursor Agent\n"
                + "  v2026.12.23-045d656\n"
                + "  Tip: Cursor CLI is now Grok Build! Run `cursor-agent update` to switch.\n"
                + "  → [Pasted text #1 +24 lines]\n"
                + "  Composer 2.5                                                            Run Everything\n"
                + "  ~\\orca\\workspaces\\BUGFLOW\\bugflow-fix-bug38012-1798528355169 ·\n"
                + "  wangsmd798-ccloud/bugflow-fix-bug38012-1798528355169\n"
                + "修改：修复流程图宽度计算，补充并发事务回滚\n"
                + "变更文件：src/main/java/FlowService.java";
        String clean = OrcaCliExecutor.cleanTerminalOutput(tui);
        assertFalse(clean.contains("Cursor Agent"));
        assertFalse(clean.contains("Composer 2.5"));
        assertFalse(clean.contains("Pasted text"));
        assertTrue(clean.contains("修复流程图宽度计算"));
        assertTrue(clean.contains("src/main/java/FlowService.java"));
    }

    @Test
    void quotaGuardDetectsCursorAndCodexQuotaErrors() {
        assertTrue(AgentQuotaGuard.isQuotaExhausted("You've hit your usage limit"));
        assertTrue(AgentQuotaGuard.isQuotaExhausted("insufficient_quota: credit balance too low"));
        assertTrue(AgentQuotaGuard.isQuotaExhausted("rate limit exceeded, HTTP 429"));
        assertTrue(AgentQuotaGuard.isQuotaExhausted("Agent cursor 额度/积分不足或触发限流"));
        assertTrue(AgentQuotaGuard.isQuotaExhausted("订阅已到期，请续费后重试"));
        assertFalse(AgentQuotaGuard.isQuotaExhausted("修复完成，已修改 FlowService.java"));
    }

    @Test
    void quotaGuardCooldownFiltersAndSwitchesAgent() {
        AgentQuotaGuard guard = new AgentQuotaGuard();
        List<String> pool = List.of("cursor", "codex");
        guard.markExhausted("cursor");
        assertTrue(guard.isCooling("cursor"));
        assertTrue(guard.remainingSeconds("cursor") > 0);
        assertEquals(List.of("codex"), guard.available(pool));
        assertEquals("codex", guard.nextAvailable("cursor", pool));
        assertNull(guard.nextAvailable("codex", pool));
        guard.markExhausted("codex");
        assertTrue(guard.available(pool).isEmpty());
        guard.reset("cursor");
        assertFalse(guard.isCooling("cursor"));
        assertEquals(List.of("cursor"), guard.available(pool));
    }
}
