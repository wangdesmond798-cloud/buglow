package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("fix_result")
public class FixResult {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private String idempotencyKey;
    private String commitList;
    private String changedFiles;
    private String testSummary;
    private Integer testPassed;
    private Long durationMs;
    private String errorMessage;
    private LocalDateTime createdAt;
}
