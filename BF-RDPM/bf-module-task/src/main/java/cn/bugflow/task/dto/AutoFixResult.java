package cn.bugflow.task.dto;

import cn.bugflow.task.entity.FixResult;
import cn.bugflow.task.entity.FixTask;
import lombok.Data;

/** 一键自动修复的执行结果 */
@Data
public class AutoFixResult {
    private FixTask task;
    private FixResult result;
    /** 执行结论说明，包含失败原因或成功提示 */
    private String message;
    /** 实际使用的本地工作副本绝对路径 */
    private String workspace;
    /** 自动创建的修复分支 */
    private String branch;
    /** 变更文件列表文本 */
    private String changedFiles;
    /** 提交列表文本 */
    private String commitList;
    /** 测试是否通过 */
    private Boolean testPassed;
    /** AI 是否执行成功（代码已修改，待人工复核测试） */
    private Boolean execSucceeded;
    /** Cursor 会话 ID，用于打开对话窗口并续聊 */
    private String chatId;
    /** 已转入后台执行，结果需稍后查询 */
    private Boolean async;
    /** 因 AI 额度用尽而失败 */
    private Boolean quotaExhausted;
}
