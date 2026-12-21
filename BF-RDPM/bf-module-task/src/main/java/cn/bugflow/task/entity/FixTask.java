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
    /** 本机 Git 工作副本绝对路径，创建任务时从项目配置带入 */
    private String workspace;
    private String baseBranch;
    private String workBranch;
    private String status;
    private String assignee;
    private String acceptance;
    private LocalDateTime timeoutAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
