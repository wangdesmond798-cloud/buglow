package cn.bugflow.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 定时任务定义（迁移自 WH 的 infra_job，使用 Spring TaskScheduler 替代 Quartz） */
@Data
@TableName("infra_job")
public class JobInfo {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    /** 1 正常 0 暂停 */
    private Integer status = 1;
    private String handlerName;
    private String handlerParam;
    private String cronExpression;
    private Integer retryCount = 0;
    private Integer retryInterval = 0;
    private Integer monitorTimeout;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
