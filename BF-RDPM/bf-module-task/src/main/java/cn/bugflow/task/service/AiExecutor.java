package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.task.entity.FixTask;

/**
 * AI 执行器统一契约。
 * CursorCliExecutor 与 OrcaCliExecutor 各自实现，二者均把结果规范化为
 * Cursor 兼容的 JSON（subtype=success / result / session_id / changedFiles），
 * 从而让 AutoFixService、ChatService 的解析与任务状态机保持复用。
 */
public interface AiExecutor {

    /** Provider 编码，与 ai_provider.code 一致：cursor / orca */
    String code();

    boolean isEnabled();

    void listen(AiStepListener listener);

    /**
     * 会话准备（首轮创建会话/worktree，返工沿用既有会话），在文件快照之前调用。
     * 实现可通过回写 task.workspace 将工作目录切换到实际执行目录（如 Orca worktree）。
     * 返回 chatId；返回空串表示首轮新建，由 execute 的结果带回 session_id。
     */
    String createChat(FixTask task, Bug bug, String workspace);

    /** 执行首轮修复，返回规范化 JSON 文本 */
    String execute(FixTask task, Bug bug, String chatId);

    /** 在同一会话上下文中追加修改条件，返回规范化 JSON 文本 */
    String chat(FixTask task, String userMessage);

    /** 自动续轮重试或通用提示词执行，返回规范化 JSON 文本 */
    String run(String prompt, String workspaceOverride, String chatId);
}
