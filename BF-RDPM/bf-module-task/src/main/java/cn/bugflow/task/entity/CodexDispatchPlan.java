package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** Codex 按模块分批派单计划 */
@Data
@TableName("codex_dispatch_plan")
public class CodexDispatchPlan {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 发起人账号ID（隔离不同成员的派单计划） */
    private Long userId;
    private String name;
    /** MANUAL / SCHEDULED */
    private String triggerType;
    /** RUNNING / COMPLETED / CANCELLED */
    private String status;
    /** 标题关键词筛选条件 */
    private String titleKeywords;
    /** 标题业务模块分组层级：0=完整路径，1/2/3=前N级 */
    private Integer titleLevel;
    /** Codex 给出的分配说明 */
    private String summary;
    private Integer batchCount;
    private Integer total;
    private Integer processed;
    private Integer succeeded;
    private Integer failed;
    private Integer skipped;
    private Boolean autoExecute;
    private LocalDateTime createdAt;
    private LocalDateTime finishedAt;
}
