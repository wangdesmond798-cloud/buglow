package cn.bugflow.system.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class NotifyMessageQuery extends PageQuery {
    private Long userId;
    private Integer readStatus;
    private String templateCode;
    private String createdDateFrom;
    private String createdDateTo;
}
