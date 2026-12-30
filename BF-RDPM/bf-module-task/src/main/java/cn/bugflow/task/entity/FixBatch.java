package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 批量修复批次：一次提交多个缺陷，串行执行，进度可查询。
 * 状态：RUNNING / COMPLETED / CANCELLED
 */
@Data
@TableName("fix_batch")
public class FixBatch {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 发起人账号ID（隔离不同成员的批量任务） */
    private Long userId;
    /** 批次名称，如「批量修复 2026-12-22 18:05」 */
    private String name;
    /** RUNNING / COMPLETED / CANCELLED */
    private String status;
    /** 缺陷总数 */
    private Integer total;
    /** 已处理数（成功+失败+跳过+取消） */
    private Integer processed;
    /** 成功数 */
    private Integer succeeded;
    /** 失败数 */
    private Integer failed;
    /** 跳过数（已有进行中任务等） */
    private Integer skipped;
    /** 当前正在处理的缺陷 ID（本地主键） */
    private Long currentBugId;
    /** 当前正在处理的缺陷编号（禅道 bugId，与缺陷列表一致；查询时回填，不落库） */
    @TableField(exist = false)
    private Long currentSourceBugId;
    /** 当前正在处理的缺陷标题 */
    private String currentBugTitle;
    /** 统一验收标准（可选） */
    private String acceptance;
    private LocalDateTime createdAt;
    private LocalDateTime finishedAt;
    /** CONTINUE / STOP，存于 fix_batch_extra */
    @TableField(exist = false)
    private String failPolicy;
    /** PRIORITY / SELECTED，存于 fix_batch_extra */
    @TableField(exist = false)
    private String sortPolicy;
}
