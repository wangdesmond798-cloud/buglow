package cn.bugflow.bug.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sync_log")
public class SyncLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private Integer fetched;
    private Integer inserted;
    @TableField("updated_count")
    private Integer updatedCount;
    private Integer skipped;
    private String error;
    private Long durationMs;
}
