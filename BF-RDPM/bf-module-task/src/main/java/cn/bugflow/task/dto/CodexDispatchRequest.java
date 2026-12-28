package cn.bugflow.task.dto;

import lombok.Data;

import java.util.List;

/** 触发 Codex 按模块/标题分批派单 */
@Data
public class CodexDispatchRequest {
    /** 批次名称，留空自动生成 */
    private String name;
    /** MANUAL / SCHEDULED */
    private String triggerType;
    /** 限定项目模块 ID 列表；为空表示全部有本地工作副本的模块 */
    private List<Long> moduleIds;
    /** 标题关键词（多个用逗号/换行分隔，!前缀表示排除）；按缺陷标题筛选范围 */
    private String titleKeywords;
    /** 按标题【业务模块路径】分组层级：0=完整路径，1/2/3=前N级；为空默认 0 */
    private Integer titleLevel;
    /** 是否按标题业务模块分批；填了 titleKeywords 或 titleLevel 时自动开启 */
    private Boolean groupByTitle;
    /** 是否分配后立即由 Cursor 串行执行，默认 true */
    private Boolean autoExecute;
    /** 统一补充验收标准 */
    private String acceptance;
    /** 任务归属账号ID（定时任务场景用于区分不同成员的本机执行，留空取当前登录用户） */
    private Long userId;
}
