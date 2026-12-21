package cn.bugflow.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_menu")
public class SysMenu {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 父菜单 ID，0 表示顶级 */
    private Long parentId;
    private String name;
    /** 权限标识，如 system:user:list */
    private String code;
    /** 类型：D=目录 M=菜单 B=按钮 */
    private String type;
    private String path;
    private String component;
    private String icon;
    private Integer sort;
    /** 是否可见：1是 0否 */
    private Integer visible;
    private Integer enabled;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
