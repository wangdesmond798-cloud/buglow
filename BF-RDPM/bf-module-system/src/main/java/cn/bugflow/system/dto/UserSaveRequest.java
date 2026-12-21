package cn.bugflow.system.dto;

import lombok.Data;

import java.util.List;

@Data
public class UserSaveRequest {
    private Long id;
    /** 登录账号，新建时必填 */
    private String username;
    /** 密码，新建时必填；编辑时留空表示不修改 */
    private String password;
    private String nickname;
    private String role;
    private Long deptId;
    private String phone;
    private String email;
    private Integer enabled;
    /** 绑定的角色 ID 列表 */
    private List<Long> roleIds;
}
