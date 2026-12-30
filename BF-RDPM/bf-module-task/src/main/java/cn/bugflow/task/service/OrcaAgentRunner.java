package cn.bugflow.task.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Orca 隔离工作树内的 Agent 无头执行器。
 * <p>
 * Orca 负责创建隔离 worktree 与 Agent 选型；实际代码修改由所选 Agent 的无头 CLI 在该 worktree 中完成：
 * <ul>
 *   <li>cursor：{@code cursor-agent --trust --yolo -p --output-format stream-json --stream-partial-output}，
 *       提示词经标准输入传入；复用 {@link CursorStream} 生成「读取 / 修改 / 执行命令」可读步骤，
 *       最终返回结构化 result 事件。</li>
 *   <li>codex：{@code codex exec -s workspace-write -c approval_policy=never --skip-git-repo-check --json -}，
 *       提示词经标准输入传入；解析 JSONL 事件生成步骤与最终回复正文。</li>
 * </ul>
 * 相比 Orca TUI 终端回读，无头模式能稳定拿到 Agent 真实回复、执行步骤与额度报错，
 * 且提示词走标准输入，彻底避开 Windows 命令行参数转义与长度限制。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrcaAgentRunner {

    private final AiProviderService providerService;
    private final ObjectMapper objectMapper;

    /** 单次执行结果；output 为规范化后的 Cursor 兼容 JSON */
    public static final class Result {
        public final String output;
        public final String sessionId;
        public final String changedFiles;
        public final boolean quotaExhausted;
        public final boolean success;
        public final String errorMessage;

        public Result(String output, String sessionId, String changedFiles,
                      boolean quotaExhausted, boolean success, String errorMessage) {
            this.output = output;
            this.sessionId = sessionId;
            this.changedFiles = changedFiles;
            this.quotaExhausted = quotaExhausted;
            this.success = success;
            this.errorMessage = errorMessage;
        }
    }

    public Result run(String agent, String prompt, Path workspace, AiStepListener listener, long timeoutSeconds) {
        String id = StringUtils.hasText(agent) ? agent.trim().toLowerCase(Locale.ROOT) : "cursor";
        return switch (id) {
            case "cursor" -> runCursor(prompt, workspace, listener, timeoutSeconds);
            case "codex" -> runCodex(prompt, workspace, listener, timeoutSeconds);
            default -> new Result(errorJson("Orca 候选池中暂不支持无头执行的 Agent：" + id
                    + "（当前支持 cursor / codex）"), null, null, false, false,
                    "Orca 候选池中暂不支持无头执行的 Agent：" + id);
        };
    }

    private Result runCursor(String prompt, Path workspace, AiStepListener listener, long timeoutSeconds) {
        String command = commandOf("cursorCommand", "ORCA_CURSOR_COMMAND", "cursor-agent.cmd", "cursor-agent");
        List<String> cmd = new ArrayList<>(List.of(command, "--trust", "--yolo", "-p",
                "--output-format", "stream-json", "--stream-partial-output"));
        // stream-json 的 --stream-partial-output 会把正文拆成单字 delta，
        // 只向进度流推送结构化操作步骤（读取/修改/执行命令等）与成段回复，避免刷屏
        AiStepListener stepProxy = listener == null ? null : new AiStepListener(s -> {
            if (isUsefulStep(s)) {
                listener.accept(s);
            }
        });
        CursorStream parser = new CursorStream(workspace.toAbsolutePath().normalize().toString(), stepProxy);
        ProcessOutcome outcome = execute(cmd, workspace, prompt, parser::accept, timeoutSeconds);
        String raw = outcome.output;
        boolean quota = AgentQuotaGuard.isQuotaExhausted(raw);
        String resultJson = parser.output();
        if (StringUtils.hasText(resultJson)) {
            JsonNode root = parseJson(resultJson);
            String subtype = root == null ? "" : root.path("subtype").asText("");
            boolean isError = root != null && root.path("is_error").asBoolean(false);
            boolean success = outcome.exitCode == 0 && !quota && !isError && "success".equalsIgnoreCase(subtype);
            String error = quota ? "Agent cursor 额度/积分不足或触发限流，已标记冷却并等待自动切换"
                    : (root == null ? null : root.path("error").asText(null));
            if (outcome.timedOut) {
                error = "cursor Agent 执行超时（" + timeoutSeconds + " 秒）";
                success = false;
            }
            if (quota && StringUtils.hasText(resultJson) && root instanceof com.fasterxml.jackson.databind.node.ObjectNode obj) {
                obj.put("quotaExhausted", true);
                try {
                    resultJson = objectMapper.writeValueAsString(obj);
                } catch (Exception ignored) {
                    // 保留原 JSON
                }
            }
            return new Result(resultJson, root == null ? null : root.path("session_id").asText(null),
                    String.join("\n", parser.editedFiles()), quota, success, error);
        }
        String error = outcome.timedOut ? "cursor Agent 执行超时（" + timeoutSeconds + " 秒）"
                : (quota ? "Agent cursor 额度/积分不足或触发限流，已标记冷却并等待自动切换"
                : (outcome.exitCode == 0 ? null : "cursor Agent 执行失败：" + brief(raw)));
        return new Result(successJson(brief(raw), quota, outcome.exitCode == 0 && !quota),
                null, String.join("\n", parser.editedFiles()), quota,
                outcome.exitCode == 0 && !quota, error);
    }

    private Result runCodex(String prompt, Path workspace, AiStepListener listener, long timeoutSeconds) {
        String command = commandOf("codexCommand", "ORCA_CODEX_COMMAND", "codex.cmd", "codex");
        List<String> cmd = new ArrayList<>(List.of(command, "exec", "-s", "workspace-write",
                "-c", "approval_policy=never", "--skip-git-repo-check", "--json", "-"));
        StringBuilder messages = new StringBuilder();
        StringBuilder errors = new StringBuilder();
        List<String> changed = new ArrayList<>();
        ProcessOutcome outcome = execute(cmd, workspace, prompt, line -> {
            JsonNode node = parseJson(line);
            if (node == null) return;
            String type = node.path("type").asText("");
            JsonNode item = node.path("item");
            String itemType = item.path("type").asText("");
            switch (type) {
                case "item.completed" -> {
                    if ("agent_message".equals(itemType)) {
                        String text = item.path("text").asText("").trim();
                        if (StringUtils.hasText(text)) {
                            messages.append(text).append('\n');
                            if (listener != null) listener.accept(text.length() > 240 ? text.substring(0, 240) + "…" : text);
                        }
                    } else if ("file_change".equals(itemType)) {
                        String path = item.path("path").asText("");
                        if (StringUtils.hasText(path) && !changed.contains(path)) {
                            changed.add(path);
                            if (listener != null) listener.accept("修改 " + path);
                        }
                    } else if ("command_execution".equals(itemType)) {
                        String shell = item.path("command").asText("");
                        if (StringUtils.hasText(shell) && listener != null) {
                            listener.accept("执行命令 " + brief(shell));
                        }
                    }
                }
                case "error" -> errors.append(node.path("message").asText("")).append('\n');
                default -> { }
            }
        }, timeoutSeconds);
        String raw = outcome.output;
        boolean quota = AgentQuotaGuard.isQuotaExhausted(raw);
        String answer = messages.toString().trim();
        boolean success = outcome.exitCode == 0 && !quota && !outcome.timedOut && StringUtils.hasText(answer);
        String error = quota ? "Agent codex 额度/积分不足或触发限流，已标记冷却并等待自动切换"
                : (outcome.timedOut ? "codex Agent 执行超时（" + timeoutSeconds + " 秒）"
                : (!StringUtils.hasText(answer) ? "codex Agent 未返回有效回复：" + brief(errors.length() > 0 ? errors.toString() : raw) : null));
        String output = successJson(StringUtils.hasText(answer) ? answer : brief(raw), quota, success);
        return new Result(output, null, String.join("\n", changed), quota, success, error);
    }

    private String commandOf(String configKey, String envKey, String windowsDefault, String unixDefault) {
        String fromEnv = System.getenv(envKey);
        if (StringUtils.hasText(fromEnv)) {
            return fromEnv.trim();
        }
        try {
            String configured = providerService == null ? null
                    : providerService.text(providerService.config("orca"), configKey);
            if (StringUtils.hasText(configured)) {
                return configured.trim();
            }
        } catch (Exception ignored) {
            // 读取控制台配置失败时回退环境变量与默认命令
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return windows ? windowsDefault : unixDefault;
    }

    private ProcessOutcome execute(List<String> cmd, Path workspace, String prompt,
                                   java.util.function.Consumer<String> lineConsumer, long timeoutSeconds) {
        List<String> wrapped = OrcaCliExecutor.wrapCommand(cmd);
        log.info("在 Orca 工作树中执行 Agent：{} 工作目录={}", String.join(" ", wrapped), workspace);
        try {
            Process process = new ProcessBuilder(wrapped)
                    .directory(workspace.toFile())
                    .redirectErrorStream(true)
                    .start();
            String payload = prompt == null ? "" : prompt;
            Thread stdinWriter = new Thread(() -> {
                try (Writer writer = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8)) {
                    writer.write(payload);
                    writer.flush();
                } catch (IOException ignored) {
                    // 进程提前退出时忽略写入失败
                }
            }, "orca-agent-stdin");
            stdinWriter.setDaemon(true);
            stdinWriter.start();

            StringBuilder raw = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (raw.length() < 400_000) {
                        raw.append(line).append('\n');
                    }
                    lineConsumer.accept(line);
                }
            }
            boolean finished = process.waitFor(Math.max(10, timeoutSeconds), TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new ProcessOutcome(raw.toString(), -1, true);
            }
            return new ProcessOutcome(raw.toString(), process.exitValue(), false);
        } catch (IOException e) {
            throw new cn.bugflow.framework.common.BizException("无法启动 Agent 无头命令（" + cmd.get(0) + "）：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new cn.bugflow.framework.common.BizException("Agent 执行被中断");
        }
    }

    private JsonNode parseJson(String text) {
        if (!StringUtils.hasText(text) || !text.trim().startsWith("{")) {
            return null;
        }
        try {
            return objectMapper.readTree(text.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private String successJson(String text, boolean quota, boolean success) {
        try {
            com.fasterxml.jackson.databind.node.ObjectNode node = objectMapper.createObjectNode();
            node.put("subtype", success ? "success" : "error");
            node.put("is_error", !success);
            node.put("result", text == null ? "" : text);
            node.put("quotaExhausted", quota);
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"subtype\":\"error\",\"is_error\":true,\"result\":\"\"}";
        }
    }

    private String errorJson(String message) {
        try {
            com.fasterxml.jackson.databind.node.ObjectNode node = objectMapper.createObjectNode();
            node.put("subtype", "error");
            node.put("is_error", true);
            node.put("error", message);
            node.put("result", message);
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"subtype\":\"error\",\"is_error\":true,\"result\":\"Agent 执行失败\"}";
        }
    }

    private static boolean isUsefulStep(String step) {
        if (!StringUtils.hasText(step)) return false;
        String s = step.trim();
        for (String prefix : new String[]{"AI 已启动", "读取 ", "修改 ", "删除 ", "执行命令 ",
                "搜索 ", "查找文件 ", "查看目录 ", "启动子任务 ", "调用工具 ", "连接中断"}) {
            if (s.startsWith(prefix)) return true;
        }
        return s.length() >= 16;
    }

    private static String brief(String text) {
        if (text == null) return "";
        String compact = text.replaceAll("\\s+", " ").trim();
        return compact.length() <= 600 ? compact : compact.substring(0, 600) + "...";
    }

    private static final class ProcessOutcome {
        final String output;
        final int exitCode;
        final boolean timedOut;

        ProcessOutcome(String output, int exitCode, boolean timedOut) {
            this.output = output;
            this.exitCode = exitCode;
            this.timedOut = timedOut;
        }
    }
}
