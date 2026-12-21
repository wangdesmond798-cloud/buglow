package cn.bugflow.system.dto;

import lombok.Data;

import java.util.Map;

@Data
public class NotifySendRequest {
    private Long userId;
    private String templateCode;
    private String content;
    private Integer type;
    private Map<String, Object> params;
}
