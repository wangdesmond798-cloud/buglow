package cn.bugflow.system.dto;

import lombok.Data;

@Data
public class JobSaveRequest {
    private Long id;
    private String name;
    private Integer status = 1;
    private String handlerName;
    private String handlerParam;
    private String cronExpression;
    private Integer retryCount = 0;
    private Integer retryInterval = 0;
    private Integer monitorTimeout;
}
