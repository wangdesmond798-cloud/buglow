package cn.bugflow.task.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/** 任务在本机的排队与执行进度 */
@Data
public class TaskProgress {
    private Long taskId;
    private Long bugId;
    private Long sourceBugId;
    private String bugTitle;
    /** QUEUED / RUNNING / DONE */
    private String state;
    private boolean rework;
    /** 排队时前面还有几个任务 */
    private int ahead;
    private Long startedAt;
    private Long finishedAt;
    private Boolean succeeded;
    private String message;
    private String latestStep;
    private List<Step> steps = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Step {
        private long at;
        private String text;
    }
}
