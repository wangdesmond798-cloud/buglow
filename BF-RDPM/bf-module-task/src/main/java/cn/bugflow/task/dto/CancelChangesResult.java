package cn.bugflow.task.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 取消修改的预览与执行结果 */
@Data
public class CancelChangesResult {
    private Long taskId;
    private String workspace;
    /** 是否可以执行还原 */
    private boolean allowed;
    /** 不可还原的原因，或执行结果说明 */
    private String message;
    /** 预览版本，确认时原样带回，防止预览后内容又发生变化 */
    private String token;
    private List<FileChange> files = new ArrayList<>();

    @Data
    public static class FileChange {
        private String path;
        /** RESTORE=恢复内容，DELETE=删除本轮新增，RECREATE=找回本轮删除 */
        private String action;
        /** 非空表示该文件存在冲突 */
        private String conflict;

        public FileChange(String path, String action, String conflict) {
            this.path = path;
            this.action = action;
            this.conflict = conflict;
        }
    }
}
