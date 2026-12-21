package cn.bugflow.task.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class TaskResultRequest {
    @NotBlank(message = "idempotencyKey 不能为空")
    private String idempotencyKey;

    private String commitList;
    private String changedFiles;
    private String testSummary;
    private Boolean testPassed;
    /** AI 执行成功（代码已修改），但测试结论需人工复核；为 true 时任务进入 REVIEWING */
    private Boolean execSucceeded;
    private Long durationMs;
    private String errorMessage;
}
