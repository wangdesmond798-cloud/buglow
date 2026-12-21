package cn.bugflow.bug.dto;

import lombok.Data;

@Data
public class BugQuery {
    private Long moduleId;
    private String fixStatus;
    private String severity;
    private String sourceStatus;
    /** 禅道解决维度筛选：SOLVED / UNSOLVED */
    private String resolveStatus;
    /** 禅道确认维度筛选：CONFIRMED / UNCONFIRMED */
    private String confirmStatus;
    private String priority;
    private String assignee;
    private String keyword;
    private String changedDateFrom;
    private String changedDateTo;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
