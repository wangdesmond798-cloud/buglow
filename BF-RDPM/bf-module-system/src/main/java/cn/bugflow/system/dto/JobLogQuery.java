package cn.bugflow.system.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class JobLogQuery extends PageQuery {
    private Long jobId;
    private Integer status;
}
