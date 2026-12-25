package cn.bugflow.task.dto;

import lombok.Data;

/** 对话追问的 AI 回复摘要 */
@Data
public class ChatResponse {
    private Long taskId;
    /** AI 本轮回复正文（修复说明） */
    private String content;
    /** 本轮变更文件 */
    private String changedFiles;
    private Boolean execSucceeded;
    private String errorMessage;
    private Long durationMs;
    /** 当前 Cursor 会话 ID */
    private String chatId;
}
