package cn.bugflow.task.dto;

import lombok.Data;

@Data
public class ReviewRequest {
    private Boolean approved;
    private String comment;
}
