package cn.bugflow.framework.auth;

import lombok.Data;

@Data
public class LoginUser {
    private Long id;
    private String username;
    private String nickname;
    private String role;
    private Long deptId;

    public static LoginUser from(SysUser user) {
        LoginUser vo = new LoginUser();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setRole(user.getRole());
        vo.setDeptId(user.getDeptId());
        return vo;
    }
}
