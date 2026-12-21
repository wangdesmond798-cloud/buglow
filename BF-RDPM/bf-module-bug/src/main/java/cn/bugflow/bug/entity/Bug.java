package cn.bugflow.bug.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("bug")
public class Bug {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long moduleId;
    private String sourceSystem;
    private Long sourceBugId;
    private String title;
    private String severity;
    private String priority;
    private String sourceStatus;
    /** 禅道解决维度：SOLVED=已解决 / UNSOLVED=未解决 */
    private String resolveStatus;
    /** 禅道确认维度：CONFIRMED=已确认 / UNCONFIRMED=未确认 */
    private String confirmStatus;
    /** 禅道中文状态名：已关闭/激活/已确认/过期Bug 等 */
    private String sourceStatusName;
    private String fixStatus;
    private String steps;
    private String assignee;
    private LocalDateTime changedDate;
    private String zentaoUrl;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String moduleName;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
