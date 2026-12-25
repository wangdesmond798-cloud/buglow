package cn.bugflow.task.dto;

import lombok.Data;

/** 对话追问请求 */
@Data
public class ChatRequest {
    /** 用户本轮输入：新的修改要求或补充条件 */
    private String message;
}
