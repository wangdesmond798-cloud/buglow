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
    private Long durationMs;
    private String errorMessage;
}
