package cn.bugflow.bug.dto;

import lombok.Data;

import java.util.List;

@Data
public class ProjectMemberSaveRequest {
    /** 普通成员用户 ID 列表，负责人由创建人固定保留 */
    private List<Long> userIds;
}
