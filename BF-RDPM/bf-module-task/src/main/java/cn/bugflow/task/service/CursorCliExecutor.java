package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.BugHistory;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.mapper.BugHistoryMapper;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.bug.service.SharedImageService;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.entity.FixTask;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cursor 无头执行器：优先读取 AI Provider 控制台保存的热配置（含 autoRetryMax / 模型 / bridge 脚本），
 * 本机路径字段由 AiProviderService 合并当前电脑的环境变量，避免不同成员互相覆盖。
 * 两种调用模式：
 *   1. bridge 模式（推荐）：配置 bridgeScript 指向 cursor-cli-bridge 的 cursor_agent.py，复用本机 IDE 登录态；
 *   2. 直连模式：bridgeScript 为空时直接调用 command，要求 CLI 本身已登录。
 * chatId 非空时通过 --resume 续接同一会话，保留上下文继续修改。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CursorCliExecutor implements AiExecutor {

    /** 与 ZentaoImageService / FileController 保持同一本机截图目录 */
    private static final Pattern STEP_IMAGE = Pattern.compile("/api/files/zentao/([A-Za-z0-9._-]+)");

    private static final int MAX_HISTORY_ITEMS = 40;
    private static final int MAX_HISTORY_CHARS = 8000;

    private final AiProviderService providerService;
    private final ProjectModuleMapper moduleMapper;
    private final BugMapper bugMapper;
    private final BugHistoryMapper bugHistoryMapper;
    private final SharedImageService sharedImageService;

    /** 当前线程上接收执行步骤的回调；设置后改用 stream-json 输出 */
    private final ThreadLocal<AiStepListener> listener = new ThreadLocal<>();

    /** 兼容旧引用：步骤回调与编辑文件收集统一收敛到 AiStepListener */
    public static final class Listener extends AiStepListener {
        public Listener(java.util.function.Consumer<String> onStep) {
            super(onStep);
        }
    }

    @Override
    public void listen(AiStepListener l) {
        if (l == null) {
            listener.remove();
        } else {
            listener.set(l);
        }
    }

    @Override
    public String code() {
        return "cursor";
    }

    @Override
    public boolean isEnabled() {
        return providerService.isEnabled("cursor");
    }

    /** AiExecutor 统一入口：Cursor 会话与具体工作目录无关，直接委托无参 createChat */
    @Override
    public String createChat(FixTask task, Bug bug, String workspace) {
        return createChat();
    }

    public String execute(FixTask task, Bug bug) {
        return execute(task, bug, null);
    }

    /** 首轮修复或续轮对话：chatId 非空时用 --resume 续接同一会话，Cursor 保留上下文 */
    @Override
    public String execute(FixTask task, Bug bug, String chatId) {
        if (!isEnabled()) {
            return "AI 执行器未启用（可在「系统管理 → AI Provider」开启 cursor，或设置 CURSOR_ENABLED=true）";
        }
        String prompt = buildPrompt(task, bug);
        String targetWorkspace = task.getWorkspace() == null || task.getWorkspace().isBlank()
                ? providerService.text(providerService.config("cursor"), "localPath") : task.getWorkspace();
        return run(prompt, targetWorkspace, chatId);
    }

    /** 构造修复提示词：项目 Agent 说明书 + 返工提醒 + 统一禁 Git/反馈约束 */
    public String buildPrompt(FixTask task, Bug bug) {
        String acceptance = task.getAcceptance() == null ? "" : task.getAcceptance();
        String reworkHint = acceptance.contains("返工任务") || acceptance.contains("继续修复")
                ? "这是基于上一轮的继续修改：请在当前本地工作区已有修改基础上继续修正，保留已正确的部分，不要撤销或覆盖已确认正确的改动；"
                : "";
        long displayBugId = bug.getSourceBugId() != null ? bug.getSourceBugId() : bug.getId();
        return String.format(
                "修复缺陷 #%d（%s）。%s复现步骤：%s。%s验收标准：%s。" +
                        "请直接在当前本地工作区目录中修改代码并运行项目测试。" +
                        "%s" +
                        "严格约束：禁止执行 git commit、git push、git pull、git fetch 以及任何 Git 操作；" +
                        "只修改本地工作区文件，验证与提交上传一律由用户手动完成。" +
                        "反馈要求：全程用中文，简明扼要；按「修改」「变更文件」「验证建议」三段组织，" +
                        "只列关键要点，不要复述需求原文、不要贴大段代码、不要输出思考过程，总长度控制在 1200 字以内。",
                displayBugId, bug.getTitle(), reworkHint, stepsForPrompt(bug.getSteps()),
                historyBlock(bug.getSourceBugId()), acceptance,
                instructionsBlock(bug.getModuleId()));
    }

    /**
     * 把前端相对图片地址换成当前电脑可直接读取的本机绝对路径：
     * 本机缓存没有时先从共享库 zentao_image 落地到当前电脑，保证同事同步的截图在本机也能被 Cursor 读取。
     */
    private String stepsForPrompt(String steps) {
        if (!StringUtils.hasText(steps)) return "";
        Matcher matcher = STEP_IMAGE.matcher(steps);
        StringBuffer out = new StringBuffer();
        Set<String> readable = new LinkedHashSet<>();
        int missing = 0;
        while (matcher.find()) {
            String name = matcher.group(1);
            Path file = sharedImageService.ensureLocal(name);
            if (file != null) {
                String abs = file.toAbsolutePath().normalize().toString().replace('\\', '/');
                readable.add(abs);
                matcher.appendReplacement(out, Matcher.quoteReplacement(abs));
            } else {
                missing++;
                matcher.appendReplacement(out, Matcher.quoteReplacement(
                        "/api/files/zentao/" + name + "（本机与共享库均缺此截图，无法查看）"));
            }
        }
        matcher.appendTail(out);
        if (!readable.isEmpty()) {
            out.append("\n本机截图绝对路径（请先用文件读取工具查看这些图片，再按图修改代码）：")
                    .append(String.join("；", readable));
        }
        if (missing > 0) {
            out.append("\n注意：有 ").append(missing)
                    .append(" 张截图缺失，请结合复现步骤文字与其他可见截图分析，不要臆测截图内容。");
        }
        return out.toString();
    }

    /** 对话追问时补上该缺陷当前电脑可见的截图绝对路径 */
    private String imagesHint(Bug bug) {
        if (bug == null || !StringUtils.hasText(bug.getSteps())) return "";
        Matcher matcher = STEP_IMAGE.matcher(bug.getSteps());
        Set<String> readable = new LinkedHashSet<>();
        while (matcher.find()) {
            Path file = sharedImageService.ensureLocal(matcher.group(1));
            if (file != null) {
                readable.add(file.toAbsolutePath().normalize().toString().replace('\\', '/'));
            }
        }
        return readable.isEmpty() ? ""
                : "\n相关缺陷截图（如需对照请先读取）：" + String.join("；", readable) + "\n";
    }

    /**
     * 禅道操作历史（时间、操作人、动作、备注、历史截图）：
     * 从共享库落地历史截图到当前电脑并给出绝对路径，保证跨成员本机都能被 Cursor 读取。
     */
    private String historyBlock(Long sourceBugId) {
        if (sourceBugId == null) return "";
        List<BugHistory> rows;
        try {
            rows = bugHistoryMapper.selectList(Wrappers.<BugHistory>lambdaQuery()
                    .eq(BugHistory::getSourceBugId, sourceBugId)
                    .orderByAsc(BugHistory::getActionDate)
                    .orderByAsc(BugHistory::getActionId)
                    .last("LIMIT " + MAX_HISTORY_ITEMS));
        } catch (Exception e) {
            log.debug("读取禅道操作历史失败 sourceBugId={}: {}", sourceBugId, e.getMessage());
            return "";
        }
        if (rows.isEmpty()) return "";
        Set<String> readableImages = new LinkedHashSet<>();
        StringBuilder sb = new StringBuilder("\n禅道操作历史（按时间顺序，含备注与历史截图）：\n");
        int used = 0;
        for (BugHistory h : rows) {
            String desc = localizeForCursor(h.getDescHtml(), readableImages);
            String comment = localizeForCursor(h.getComment(), readableImages);
            String note = mergeNote(desc, comment);
            String line = String.format("- %s %s %s：%s",
                    h.getActionDate() == null ? "" : h.getActionDate().toString(),
                    StringUtils.hasText(h.getActor()) ? h.getActor() : "未知",
                    StringUtils.hasText(h.getActionName()) ? h.getActionName() : "操作",
                    note);
            if (used + line.length() > MAX_HISTORY_CHARS) {
                sb.append("- ...（历史记录过长，已截断）\n");
                break;
            }
            sb.append(line).append('\n');
            used += line.length();
        }
        if (!readableImages.isEmpty()) {
            sb.append("历史截图绝对路径（请先读取这些图片，再结合历史备注修改代码）：")
                    .append(String.join("；", readableImages)).append('\n');
        }
        return sb.toString();
    }

    /** 把历史富文本里的图片地址换成当前电脑绝对路径，并记录可读截图 */
    private String localizeForCursor(String html, Set<String> readable) {
        if (!StringUtils.hasText(html)) return "";
        Matcher matcher = STEP_IMAGE.matcher(html);
        StringBuffer out = new StringBuffer();
        while (matcher.find()) {
            String name = matcher.group(1);
            Path file = sharedImageService.ensureLocal(name);
            if (file != null) {
                String abs = file.toAbsolutePath().normalize().toString().replace('\\', '/');
                readable.add(abs);
                matcher.appendReplacement(out, Matcher.quoteReplacement(abs));
            } else {
                matcher.appendReplacement(out, Matcher.quoteReplacement("[缺失截图 " + name + "]"));
            }
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** 历史描述与备注去标签、合并去重 */
    private String mergeNote(String desc, String comment) {
        String a = plainText(desc);
        String b = plainText(comment);
        if (a.isEmpty()) return b;
        if (b.isEmpty() || a.equals(b)) return a;
        return a + "；备注：" + b;
    }

    private String plainText(String html) {
        if (!StringUtils.hasText(html)) return "";
        return html.replaceAll("(?is)<br\\s*/?>", " ")
                .replaceAll("(?s)<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replaceAll("\\s+", " ").trim();
    }

    /** 对话追问：把用户本轮输入直接发给 Cursor，在当前会话上下文中继续修改 */
    @Override
    public String chat(FixTask task, String userMessage) {
        if (!isEnabled()) {
            return "AI 执行器未启用（可在「系统管理 → AI Provider」开启 cursor）";
        }
        Long moduleId = null;
        Bug bug = task.getBugId() == null ? null : bugMapper.selectById(task.getBugId());
        if (bug != null) {
            moduleId = bug.getModuleId();
        }
        String prompt = userMessage + "\n\n严格约束：只在当前本地工作区修改代码，禁止执行 git commit、git push、git pull、git fetch 以及任何 Git 操作；验证与提交上传一律由用户手动完成。"
                + imagesHint(bug)
                + historyBlock(bug == null ? null : bug.getSourceBugId())
                + instructionsBlock(moduleId)
                + "反馈要求：全程用中文，简明扼要；按「修改」「变更文件」「验证建议」三段组织，只列关键要点，不要复述需求原文、不要贴大段代码、不要输出思考过程，总长度控制在 1200 字以内。";
        String targetWorkspace = task.getWorkspace() == null || task.getWorkspace().isBlank()
                ? providerService.text(providerService.config("cursor"), "localPath") : task.getWorkspace();
        return run(prompt, targetWorkspace, task.getChatId());
    }

    /** 读取项目 Agent 说明书 */
    public String instructionsOf(Long moduleId) {
        if (moduleId == null) {
            return "";
        }
        try {
            ProjectModule module = moduleMapper.selectById(moduleId);
            String instructions = module == null ? null : module.getAgentInstructions();
            return StringUtils.hasText(instructions) ? instructions.trim() : "";
        } catch (Exception e) {
            log.debug("读取项目 Agent 说明书失败 moduleId={} reason={}", moduleId, e.getMessage());
            return "";
        }
    }

    /** 说明书块：AI 执行与对话追问都会带上，要求严格遵守 */
    private String instructionsBlock(Long moduleId) {
        String instructions = instructionsOf(moduleId);
        if (!StringUtils.hasText(instructions)) {
            return "";
        }
        return "\n项目 Agent 说明书（必须严格遵守，与一般要求冲突时以说明书为准）：\n" + instructions
                + "\n请逐条核对上述说明书后再动代码，并在反馈中说明遵守情况。\n";
    }

    /** 创建一个新的 Cursor 会话，返回 chatId；直连模式下返回空串（由首轮响应带出 session_id） */
    public String createChat() {
        if (!isEnabled()) {
            return "";
        }
        JsonNode cfg = providerService.config("cursor");
        String bridge = providerService.text(cfg, "bridgeScript", "bridge_script");
        long timeout = providerService.intValue(cfg, 600, "timeoutSeconds", "timeout_seconds");
        if (!StringUtils.hasText(bridge)) {
            // 直连模式：cursor-agent create-chat
            try {
                List<String> cmd = new ArrayList<>(Arrays.asList(providerService.text(cfg, "command", "python"), "create-chat"));
                Process process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
                String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    return "";
                }
                String[] lines = out.split("\\R");
                return process.exitValue() == 0 && lines.length > 0 ? lines[0].trim() : "";
            } catch (Exception e) {
                log.warn("直连模式创建会话失败：{}", e.getMessage());
                return "";
            }
        }
        Path script = Path.of(bridge);
        if (!Files.isRegularFile(script)) {
            throw new BizException("Cursor bridge 脚本不存在: " + bridge + "（请在「系统管理 → AI Provider」或本机环境变量 CURSOR_BRIDGE_SCRIPT 中修正）");
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(providerService.text(cfg, "pythonPath", "python_path", "python"));
        cmd.add(bridge);
        cmd.add("--create-chat");
        cmd.add("--timeout");
        cmd.add(String.valueOf(timeout));
        try {
            log.info("创建 Cursor 会话命令：{}", String.join(" ", cmd));
            Process process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BizException("创建 Cursor 会话超时（" + timeout + " 秒）");
            }
            log.info("创建 Cursor 会话输出：exit={} out={}", process.exitValue(), out);
            String[] lines = out.split("\\R");
            if (process.exitValue() != 0 || lines.length == 0 || lines[0].isBlank()) {
                throw new BizException("创建 Cursor 会话失败：" + out);
            }
            return lines[0].trim();
        } catch (IOException e) {
            throw new BizException("创建 Cursor 会话失败：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("创建 Cursor 会话被中断");
        }
    }

    @Override
    public String run(String prompt, String workspaceOverride, String chatId) {
        if (!isEnabled()) {
            return "AI 执行器未启用";
        }
        JsonNode cfg = providerService.config("cursor");
        long timeout = providerService.intValue(cfg, 600, "timeoutSeconds", "timeout_seconds");
        String effectiveWorkspace = workspaceOverride == null || workspaceOverride.isBlank()
                ? providerService.text(cfg, "localPath") : workspaceOverride;
        if (effectiveWorkspace == null || effectiveWorkspace.isBlank()) {
            throw new BizException("请先配置项目本地工作副本路径，或配置本机环境变量 BUGFLOW_LOCAL_PATH");
        }
        if (prompt == null || prompt.isBlank()) {
            throw new BizException("任务提示词为空，无法调用 Cursor");
        }

        String bridge = providerService.text(cfg, "bridgeScript", "bridge_script");
        boolean useBridge = StringUtils.hasText(bridge);
        List<String> cmd = useBridge ? buildBridgeCommand(prompt, effectiveWorkspace, chatId, cfg, timeout)
                : buildDirectCommand(prompt, chatId, cfg);
        AiStepListener l = listener.get();
        boolean stream = l != null && (!useBridge || supportsStream(bridge));
        if (stream) {
            cmd.set(cmd.indexOf("--output-format") + 1, "stream-json");
        } else if (l != null) {
            l.accept("AI 正在执行（当前 bridge 脚本不支持实时步骤）");
        }
        log.info("调用 Cursor {} 工作副本={} 模型={} 会话={}", useBridge ? "bridge 模式" : "直连模式",
                effectiveWorkspace, providerService.text(cfg, "model"),
                chatId == null || chatId.isBlank() ? "新建" : chatId);

        try {
            ProcessBuilder pb = new ProcessBuilder(cmd)
                    .directory(Path.of(effectiveWorkspace).toFile())
                    .redirectErrorStream(true);
            Process process = pb.start();
            String output;
            if (stream) {
                CursorStream parser = new CursorStream(Path.of(effectiveWorkspace).toAbsolutePath().normalize().toString(), l);
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        parser.accept(line);
                    }
                }
                parser.editedFiles().forEach(l::edited);
                output = parser.output();
            } else {
                output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            }
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BizException("Cursor 执行超时（" + timeout + " 秒）");
            }
            int exitCode = process.exitValue();
            if (exitCode != 0) {
                log.warn("Cursor 执行返回非零退出码={} 输出摘要={}", exitCode,
                        output.length() > 500 ? output.substring(0, 500) : output);
            }
            return output;
        } catch (IOException e) {
            throw new BizException("调用 Cursor 失败: " + e.getMessage()
                    + "（bridge 模式请检查 AI Provider 配置中的 pythonPath/bridgeScript，直连模式请检查 command 与 PATH）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("Cursor 执行被中断");
        }
    }

    /** 旧版 bridge 脚本可能不接受 stream-json，此时继续用 json */
    private boolean supportsStream(String bridge) {
        try {
            return new String(Files.readAllBytes(Path.of(bridge)), StandardCharsets.UTF_8).contains("stream-json");
        } catch (IOException e) {
            return false;
        }
    }

    /** 兼容旧调用 */
    public String run(String prompt, String workspaceOverride) {
        return run(prompt, workspaceOverride, null);
    }

    /** bridge 模式：python cursor_agent.py --workspace W --model M --output-format json --force --timeout T [--resume C] --prompt P */
    private List<String> buildBridgeCommand(String prompt, String effectiveWorkspace, String chatId,
                                            JsonNode cfg, long timeout) {
        String bridge = providerService.text(cfg, "bridgeScript", "bridge_script");
        Path script = Path.of(bridge);
        if (!Files.isRegularFile(script)) {
            throw new BizException("Cursor bridge 脚本不存在: " + bridge);
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(providerService.text(cfg, "pythonPath", "python_path", "python"));
        cmd.add(bridge);
        cmd.add("--workspace");
        cmd.add(effectiveWorkspace);
        String model = providerService.text(cfg, "model");
        if (StringUtils.hasText(model)) {
            cmd.add("--model");
            cmd.add(model);
        }
        cmd.add("--output-format");
        cmd.add("json");
        cmd.add("--force");
        cmd.add("--timeout");
        cmd.add(String.valueOf(timeout));
        if (chatId != null && !chatId.isBlank()) {
            cmd.add("--resume");
            cmd.add(chatId);
        }
        cmd.add("--prompt");
        cmd.add(prompt);
        return cmd;
    }

    /** 直连模式：agent -p --force --output-format json [--resume C] prompt */
    private List<String> buildDirectCommand(String prompt, String chatId, JsonNode cfg) {
        String command = providerService.text(cfg, "command", "python");
        List<String> cmd = new ArrayList<>(Arrays.asList(command, "-p", "--force", "--output-format", "json"));
        String model = providerService.text(cfg, "model");
        if (StringUtils.hasText(model)) {
            cmd.add("--model");
            cmd.add(model);
        }
        if (chatId != null && !chatId.isBlank()) {
            cmd.add("--resume");
            cmd.add(chatId);
        }
        cmd.add(prompt);
        return cmd;
    }
}
