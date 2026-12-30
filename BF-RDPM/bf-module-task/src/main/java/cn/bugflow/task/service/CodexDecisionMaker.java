package cn.bugflow.task.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 以 Codex 无头模式（codex exec，只读沙箱）作为 Orca 统筹链路的 Agent 决策者。
 *
 * 相比在 Orca 终端里拉起交互式 TUI，codex exec 通过标准输入接收提示词、直接返回 stdout，
 * 不依赖 TUI 空闲探测与屏幕快照解析，适合无人值守的缺陷路由决策。
 * 决策结果仍受执行候选池约束：只输出候选池内的 Agent ID 才会被采纳。
 */
@Slf4j
public final class CodexDecisionMaker {

    private CodexDecisionMaker() {
    }

    /** 构造仅做判断、不触碰代码的选型提示词 */
    public static String buildPrompt(String title, String steps, String moduleName, List<String> candidates) {
        String pool = String.join("、", candidates);
        return "你是 BUGFLOW 的 Agent 路由决策者，只做判断，不修改任何文件、不执行任何命令。\n"
                + "当前可执行 Agent 候选：" + pool + "（agent 字段必须精确等于其中之一）。\n"
                + "缺陷标题：" + safe(title) + "\n"
                + "复现步骤：" + safe(steps) + "\n"
                + "所属模块：" + safe(moduleName) + "\n"
                + "请按缺陷涉及的技术栈与修改范围，选择最适合的 Agent。\n"
                + "只输出一个 JSON 对象，不要输出其它文字：{\"agent\":\"<候选ID>\",\"reason\":\"<不超过30字的中文理由>\"}";
    }

    /** 调用 codex exec 做一次只读决策；无法得到候选池内的有效结果时返回 null */
    public static OrcaAgentRouter.Decision decide(String command, String prompt,
                                                   List<String> candidates, long timeoutSeconds) {
        if (candidates == null || candidates.isEmpty() || !StringUtils.hasText(prompt)) {
            return null;
        }
        String exe = StringUtils.hasText(command) ? command.trim() : defaultCommand();
        List<String> cmd = new ArrayList<>(List.of(exe, "exec",
                "--sandbox", "read-only", "--skip-git-repo-check", "-"));
        try {
            Process process = new ProcessBuilder(OrcaCliExecutor.wrapCommand(cmd))
                    .redirectErrorStream(true).start();
            try (OutputStream os = process.getOutputStream()) {
                os.write(prompt.getBytes(StandardCharsets.UTF_8));
            }
            String output = OrcaCliExecutor.decodeOutput(process.getInputStream().readAllBytes());
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                log.warn("Codex 决策者超时（{} 秒），回退到规则路由", timeoutSeconds);
                return null;
            }
            if (process.exitValue() != 0) {
                log.warn("Codex 决策者返回错误 exit={} output={}", process.exitValue(), brief(output));
                return null;
            }
            OrcaAgentRouter.Decision decision = OrcaAgentRouter.parseDecision(output, candidates);
            if (decision == null) {
                log.warn("Codex 决策者未返回候选池内的有效 Agent：{}", brief(output));
            }
            return decision;
        } catch (Exception e) {
            log.warn("无法调用 Codex 决策者，回退到规则路由：{}", e.getMessage());
            return null;
        }
    }

    public static String defaultCommand() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return windows ? "codex.cmd" : "codex";
    }

    private static String safe(String value) {
        return StringUtils.hasText(value) ? value.trim().replaceAll("\\s+", " ") : "无";
    }

    private static String brief(String text) {
        if (text == null) return "";
        String compact = text.replaceAll("\\s+", " ").trim();
        return compact.length() <= 400 ? compact : compact.substring(0, 400) + "...";
    }
}
