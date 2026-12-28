package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 批量修复批次中的单个缺陷项。
 * 状态：PENDING / RUNNING / SUCCESS / FAILED / SKIPPED / CANCELLED
 */
@Data
@TableName("fix_batch_item")
public class FixBatchItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long batchId;
    private Long bugId;
    /** 禅道缺陷编号，与缺陷列表「编号」列一致；查询时关联 bug 表回填，不落库 */
    @TableField(exist = false)
    private Long sourceBugId;
    private String bugTitle;
    /** PENDING / RUNNING / SUCCESS / FAILED / SKIPPED / CANCELLED */
    private String status;
    /** 执行后关联的修复任务 ID */
    private Long taskId;
    /** Cursor 会话 ID，用于打开 AI 对话 */
    private String chatId;
    /** 结果说明 / 跳过原因 / 失败原因 */
    private String message;
    /** 变更文件列表 */
    private String changedFiles;
    private LocalDateTime createdAt;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
}
