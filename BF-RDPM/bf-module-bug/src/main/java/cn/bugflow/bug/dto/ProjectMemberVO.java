package cn.bugflow.bug.dto;

import lombok.Data;

/** 项目成员展示对象 */
@Data
public class ProjectMemberVO {
    private Long userId;
    private String username;
    private String nickname;
    private String role;
    private Long deptId;
}
