package cn.bugflow.bug.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 项目需求：可从禅道 story 同步，也可手工维护 */
@Data
@TableName("requirement")
public class Requirement {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long moduleId;
    private String sourceSystem;
    private Long sourceStoryId;
    private String title;
    private String description;
    /** 禅道原始状态 */
    private String sourceStatus;
    /** 本地统一状态：DRAFT/REVIEWING/DEVELOPING/TESTING/DONE */
    private String status;
    private String priority;
    private String assignee;
    private LocalDateTime changedDate;
    private String zentaoUrl;
    @TableField(exist = false)
    private String moduleName;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
