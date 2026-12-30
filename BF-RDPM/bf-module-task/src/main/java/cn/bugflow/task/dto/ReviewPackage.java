package cn.bugflow.task.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 供人工复核的变更包 */
@Data
public class ReviewPackage {
    private String summary;
    private List<String> files = new ArrayList<>();
    /** result=执行结果记录 / summary=从 AI 说明中提取 / none=未识别 */
    private String filesSource;
    private List<String> risks = new ArrayList<>();
    private List<String> testPoints = new ArrayList<>();
    private List<Check> checks = new ArrayList<>();

    @Data
    public static class Check {
        private String id;
        private String text;
        private boolean checked;
    }
}
