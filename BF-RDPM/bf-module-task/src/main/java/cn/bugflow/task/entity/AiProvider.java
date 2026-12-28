package cn.bugflow.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** AI Provider 配置：类型、启停与配置 JSON；本机路径字段优先取本机环境变量 */
@Data
@TableName("ai_provider")
public class AiProvider {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String code;
    private String name;
    private String type;
    private Integer enabled;
    private String configJson;
    private Integer sort;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 合并本机环境变量后的实际生效配置（不落库） */
    @TableField(exist = false)
    private String effectiveConfigJson;
    /** env=来自本机环境变量覆盖，db=直接使用界面保存的共享配置 */
    @TableField(exist = false)
    private String effectiveSource;
}
