package cn.bugflow.task.dto;

import lombok.Data;

/** AI Provider 配置保存请求：修改后立即生效，无需重启后端 */
@Data
public class AiProviderSaveRequest {
    private Boolean enabled;
    private String configJson;
}
