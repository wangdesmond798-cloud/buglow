package cn.bugflow.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 站内信消息（迁移自 WH 的 NotifyMessage） */
@Data
@TableName("sys_notify_message")
public class NotifyMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    /** 1 后台用户 */
    private Integer userType = 1;
    private String templateCode;
    private String templateNickname;
    private String templateContent;
    /** JSON 参数文本 */
    private String templateParams;
    private Integer templateType;
    /** 1 已读 0 未读 */
    private Integer readStatus = 0;
    private LocalDateTime readTime;
    private LocalDateTime createdAt;
}
