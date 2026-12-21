package cn.bugflow.system.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class JobQuery extends PageQuery {
    private Integer status;
    private String handlerName;
}
