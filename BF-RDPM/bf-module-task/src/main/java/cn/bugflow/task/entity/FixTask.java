package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("fix_task")
public class FixTask {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 发起人账号ID（本地后端执行归属，隔离不同成员的任务） */
    private Long userId;
    /** 本地缺陷主键（fix_task.bug_id） */
    private Long bugId;
    /** 禅道 bugId，仅展示用，不落库 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Long sourceBugId;
    /** 本机是否有可还原的改动快照，仅展示用，不落库 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Boolean cancelable;
    /** 以下字段查询时回填，不落库 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String bugTitle;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String bugFixStatus;
    /** 同一缺陷下的第几轮任务，从 1 开始 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Integer round;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Integer totalRounds;
    /** 替代本轮的新任务 ID */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Long supersededBy;
    /** 本机后台执行状态：QUEUED / RUNNING */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String runState;
    private String idempotencyKey;
    private String repo;
    /** 本机 Git 工作副本绝对路径，创建任务时从项目配置带入 */
    private String workspace;
    private String baseBranch;
    private String workBranch;
    /** Cursor / Orca 会话 ID，多轮对话通过 --resume 或 Orca 终端句柄续接 */
    private String chatId;
    /** 本轮任务使用的 AI Provider 编码：cursor / orca；为空按历史任务处理为 cursor */
    private String aiProvider;
    private String status;
    private String assignee;
    private String acceptance;
    private LocalDateTime timeoutAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
