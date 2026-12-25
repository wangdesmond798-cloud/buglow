package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** AI 修复对话中的一条消息 */
@Data
@TableName("fix_chat_message")
public class FixChatMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    /** USER / ASSISTANT / SYSTEM */
    private String role;
    private String content;
    private String changedFiles;
    private Boolean execSucceeded;
    private String errorMessage;
    private Long durationMs;
    private LocalDateTime createdAt;
}
