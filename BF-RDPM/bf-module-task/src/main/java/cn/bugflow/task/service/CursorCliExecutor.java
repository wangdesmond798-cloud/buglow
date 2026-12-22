package cn.bugflow.task.service;

import cn.bugflow.framework.common.BizException;
import cn.bugflow.bug.entity.Bug;
import cn.bugflow.task.entity.FixTask;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Cursor 无头执行器。
 * 默认关闭（CURSOR_ENABLED=false），不会修改任何代码。
 * 两种调用模式：
 *   1. bridge 模式（推荐）：配置 ai.cursor.bridge-script 指向 cursor-cli-bridge 的 cursor_agent.py，
 *      由脚本复用本机 Cursor IDE 登录态（解密 token 注入 CURSOR_AUTH_TOKEN），无需单独登录或 API key；
 *   2. 直连模式：未配置 bridge 时，直接调用 ai.cursor.command（默认 agent），要求 CLI 本身已登录。
 * 优先使用任务携带的项目本地工作副本路径，未配置时回退全局 ai.cursor.workspace。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CursorCliExecutor {

    @Value("${ai.cursor.enabled:false}")
    private boolean enabled;
    @Value("${ai.cursor.command:agent}")
    private String command;
    @Value("${ai.cursor.timeout-seconds:600}")
    private long timeoutSeconds;
    @Value("${ai.cursor.workspace:}")
    private String workspace;
    @Value("${ai.cursor.bridge-script:}")
    private String bridgeScript;
    @Value("${ai.cursor.python:python}")
    private String python;
    @Value("${ai.cursor.model:composer-2.5}")
    private String model;

    public boolean isEnabled() {
        return enabled;
    }

    public String execute(FixTask task, Bug bug) {
        if (!enabled) {
            return "AI 执行器未启用（CURSOR_ENABLED=false），未执行真实代码修改";
        }
        String reworkHint = task.getAcceptance() != null && task.getAcceptance().contains("返工任务")
                ? "这是返工任务：上一轮修改未通过人工复核，请在当前本地工作区已有修改基础上继续修正，保留已正确的部分，不要撤销或覆盖已确认正确的改动；"
                : "";
        long displayBugId = bug.getSourceBugId() != null ? bug.getSourceBugId() : bug.getId();
        String prompt = String.format(
                "修复缺陷 #%d（%s）。%s复现步骤：%s。验收标准：%s。请直接在当前本地工作区目录中修改代码并运行项目测试，输出变更文件与测试结果。" +
                        "严格约束：禁止执行 git commit、git push、git pull、git fetch 以及任何 Git 操作；" +
                        "只修改本地工作区文件，验证与提交上传一律由用户手动完成。",
                displayBugId, bug.getTitle(), reworkHint, bug.getSteps(), task.getAcceptance());
        String targetWorkspace = task.getWorkspace() == null || task.getWorkspace().isBlank()
                ? workspace : task.getWorkspace();
        return run(prompt, targetWorkspace);
    }

    public String run(String prompt, String workspaceOverride) {
        if (!enabled) {
            return "AI 执行器未启用";
        }
        String effectiveWorkspace = workspaceOverride == null || workspaceOverride.isBlank()
                ? workspace : workspaceOverride;
        if (effectiveWorkspace == null || effectiveWorkspace.isBlank()) {
            throw new BizException("请先配置项目本地工作副本路径，或配置 ai.cursor.workspace");
        }
        if (prompt == null || prompt.isBlank()) {
            throw new BizException("任务提示词为空，无法调用 Cursor");
        }

        boolean useBridge = bridgeScript != null && !bridgeScript.isBlank();
        List<String> cmd = useBridge ? buildBridgeCommand(prompt, effectiveWorkspace)
                : buildDirectCommand(prompt);
        log.info("调用 Cursor {} 工作副本={} 模型={}", useBridge ? "bridge 模式" : "直连模式",
                effectiveWorkspace, useBridge ? model : command);

        try {
            ProcessBuilder pb = new ProcessBuilder(cmd)
                    .directory(Path.of(effectiveWorkspace).toFile())
                    .redirectErrorStream(true);
            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BizException("Cursor 执行超时（" + timeoutSeconds + " 秒）");
            }
            int exitCode = process.exitValue();
            if (exitCode != 0) {
                log.warn("Cursor 执行返回非零退出码={} 输出摘要={}", exitCode,
                        output.length() > 500 ? output.substring(0, 500) : output);
            }
            return output;
        } catch (IOException e) {
            throw new BizException("调用 Cursor 失败: " + e.getMessage()
                    + "（bridge 模式请检查 ai.cursor.python / ai.cursor.bridge-script，直连模式请检查 ai.cursor.command 与 PATH）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("Cursor 执行被中断");
        }
    }

    /** bridge 模式：python cursor_agent.py --workspace W --model M --output-format json --force --timeout T --prompt P */
    private List<String> buildBridgeCommand(String prompt, String effectiveWorkspace) {
        Path script = Path.of(bridgeScript);
        if (!Files.isRegularFile(script)) {
            throw new BizException("Cursor bridge 脚本不存在: " + bridgeScript);
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(python);
        cmd.add(bridgeScript);
        cmd.add("--workspace");
        cmd.add(effectiveWorkspace);
        cmd.add("--model");
        cmd.add(model);
        cmd.add("--output-format");
        cmd.add("json");
        cmd.add("--force");
        cmd.add("--timeout");
        cmd.add(String.valueOf(timeoutSeconds));
        cmd.add("--prompt");
        cmd.add(prompt);
        return cmd;
    }

    /** 直连模式：agent -p --force --output-format json prompt */
    private List<String> buildDirectCommand(String prompt) {
        return new ArrayList<>(Arrays.asList(command, "-p", "--force", "--output-format", "json", prompt));
    }
}
