package cn.bugflow.system.dto;

import lombok.Data;

import java.util.List;

@Data
public class RoleSaveRequest {
    private Long id;
    private String name;
    private String code;
    private String description;
    private Integer enabled;
    /** 绑定的菜单 ID 列表 */
    private List<Long> menuIds;
}
