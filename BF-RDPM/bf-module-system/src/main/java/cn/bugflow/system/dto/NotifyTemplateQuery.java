package cn.bugflow.system.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class NotifyTemplateQuery extends PageQuery {
    private Integer type;
    private Integer status;
}
