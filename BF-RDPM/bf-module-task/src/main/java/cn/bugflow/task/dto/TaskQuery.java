package cn.bugflow.task.dto;

import lombok.Data;

@Data
public class TaskQuery {
    private String status;
    private String assignee;
    private String repo;
    private String keyword;
    private String createdDateFrom;
    private String createdDateTo;
}
