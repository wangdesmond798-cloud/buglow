package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("fix_task")
public class FixTask {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long bugId;
    private String idempotencyKey;
    private String repo;
    private String baseBranch;
    private String workBranch;
    private String status;
    private String assignee;
    private String acceptance;
    private LocalDateTime timeoutAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
