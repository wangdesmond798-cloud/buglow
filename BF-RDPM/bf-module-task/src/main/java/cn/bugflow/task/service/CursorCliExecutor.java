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
import java.util.concurrent.TimeUnit;

/**
 * Cursor 无头执行器骨架。
 * 默认关闭（CURSOR_ENABLED=false），不会修改任何代码。启用后优先使用任务携带的项目本地工作副本路径，未配置时回退全局 ai.cursor.workspace。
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

    public boolean isEnabled() {
        return enabled;
    }

    public String execute(FixTask task, Bug bug) {
        if (!enabled) {
            return "AI 执行器未启用（CURSOR_ENABLED=false），未执行真实代码修改";
        }
        String prompt = String.format(
                "修复缺陷 #%d（%s）。复现步骤：%s。验收标准：%s。当前已切换到本地工作分支 %s，请直接在该本地工作区修改代码并运行项目测试，输出变更文件与测试结果。" +
                        "严格约束：禁止执行 git commit、git push、git pull、git fetch 以及任何会改写 Git 历史或同步远端仓库的操作；" +
                        "只修改本地工作区文件，并让所有改动保持未提交状态，验证与提交上传一律由用户手动完成。",
                bug.getId(), bug.getTitle(), bug.getSteps(), task.getAcceptance(), task.getWorkBranch());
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
        Path promptFile;
        try {
            promptFile = Files.createTempFile("bugflow-prompt-", ".txt");
            Files.writeString(promptFile, prompt, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new BizException("写入提示词临时文件失败: " + e.getMessage());
        }
        ProcessBuilder pb = new ProcessBuilder(command, "-p", "--force", "--output-format", "json", prompt)
                .directory(Path.of(effectiveWorkspace).toFile())
                .redirectErrorStream(true);
        try {
            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BizException("Cursor 执行超时");
            }
            return output;
        } catch (IOException e) {
            throw new BizException("调用 Cursor CLI 失败: " + e.getMessage() + "（请检查 ai.cursor.command 与 PATH）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("Cursor 执行被中断");
        } finally {
            try {
                Files.deleteIfExists(promptFile);
            } catch (IOException ignored) {
                log.debug("清理临时提示词文件失败");
            }
        }
    }
}
