package cn.bugflow.task.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 任务留言或复核意见 */
@Data
public class TaskComment {
    private Long id;
    private Long taskId;
    /** COMMENT / APPROVE / FORCE_APPROVE / REJECT / REWORK / SYSTEM */
    private String kind;
    private Long userId;
    private String author;
    private String content;
    private LocalDateTime createdAt;
}
