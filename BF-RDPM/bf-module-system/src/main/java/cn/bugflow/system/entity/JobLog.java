package cn.bugflow.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 定时任务执行日志（迁移自 WH 的 infra_job_log） */
@Data
@TableName("infra_job_log")
public class JobLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long jobId;
    private String handlerName;
    private String handlerParam;
    private Integer executeIndex = 1;
    private LocalDateTime beginTime;
    private LocalDateTime endTime;
    /** 毫秒 */
    private Integer duration;
    /** 1 成功 0 失败 */
    private Integer status;
    private String result;
    private LocalDateTime createdAt;
}
