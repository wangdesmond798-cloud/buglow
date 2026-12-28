package cn.bugflow.bug.dto;

import lombok.Data;

@Data
public class SyncResult {
    private int fetched;
    private int inserted;
    private int updated;
    private int skipped;
    /** 其中：需求新增 / 更新数量（inserted / updated 为缺陷+需求合计） */
    private int storyInserted;
    private int storyUpdated;
    /** 跳过（未配置或失败）的项目数 */
    private int skippedProjects;
    /** 本次同步从执行者本机补入共享库的截图数 */
    private int sharedImages;
    /** 共享库当前截图总数 */
    private int sharedImagesTotal;
    /** 后台已提交补拉历史的缺陷数 */
    private int historyQueued;
    private String error;

    /** 累积多个项目的错误，用分号分隔，避免只保留最后一条 */
    public void appendError(String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        this.error = (this.error == null || this.error.isBlank())
                ? message : this.error + "；" + message;
    }
}
