package cn.bugflow.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 站内信/消息提醒模板（迁移自 WH 的 NotifyTemplate） */
@Data
@TableName("sys_notify_template")
public class NotifyTemplate {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String code;
    /** 1 系统通知 2 业务提醒 3 公告 */
    private Integer type;
    private String nickname;
    private String content;
    /** 1 启用 0 停用 */
    private Integer status;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
