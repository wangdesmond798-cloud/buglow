package cn.bugflow.task.dto;

import lombok.Data;

import java.util.List;

/** 人工复核不通过后的重新修改请求 */
@Data
public class ReworkRequest {
    /** 复核意见：为什么上一轮结果不对、本轮需要改什么 */
    private String comment;

    /** 可选：本轮验收标准；为空则继承上一轮任务的验收标准 */
    private List<String> acceptance;
}
