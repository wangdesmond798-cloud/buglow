package cn.bugflow.bug.dto;

import lombok.Data;

@Data
public class RequirementQuery {
    private Long moduleId;
    private String status;
    private String priority;
    private String assignee;
    private String keyword;
    private String changedDateFrom;
    private String changedDateTo;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
