package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 派单计划中的一条缺陷分配明细 */
@Data
@TableName("codex_dispatch_item")
public class CodexDispatchItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    /** 批次序号，从 1 开始 */
    private Integer batchNo;
    private Long moduleId;
    private String moduleName;
    /** 从缺陷标题【】解析出的业务模块路径（按标题分批时有值） */
    private String titleGroup;
    private Long bugId;
    private String bugTitle;
    /** Codex 对本批的分配理由 */
    private String reason;
    /** PENDING / RUNNING / SUCCESS / FAILED / SKIPPED / CANCELLED */
    private String status;
    private Long taskId;
    private String chatId;
    private String message;
    private String changedFiles;
    private LocalDateTime createdAt;
    private LocalDateTime finishedAt;
}
