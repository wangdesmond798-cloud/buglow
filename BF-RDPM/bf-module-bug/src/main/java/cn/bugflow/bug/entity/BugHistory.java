package cn.bugflow.bug.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 禅道缺陷操作历史与评论缓存（REST v1 不返回 actions，由 session JSON 通道补拉） */
@Data
@TableName("bug_history")
public class BugHistory {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sourceBugId;
    private Long actionId;
    private String actor;
    private String action;
    private String actionName;
    private LocalDateTime actionDate;
    /** 备注/评论富文本 */
    private String comment;
    /** 禅道生成的中文历史描述（含加粗等 HTML） */
    private String descHtml;
    /** 字段变更明细 JSON */
    private String historyJson;
    private LocalDateTime createdAt;
}
