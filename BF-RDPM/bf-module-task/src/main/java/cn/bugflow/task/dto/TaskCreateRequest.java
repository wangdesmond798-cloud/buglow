package cn.bugflow.task.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class TaskCreateRequest {
    @NotNull(message = "bugId 不能为空")
    private Long bugId;

    @NotBlank(message = "idempotencyKey 不能为空")
    private String idempotencyKey;

    /** 验收标准；代码仓库与基准分支由后端从缺陷所属项目配置读取 */
    private List<String> acceptance;
}
