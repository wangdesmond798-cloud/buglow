package cn.bugflow.task.dto;

import lombok.Data;

import java.util.List;

@Data
public class ReviewRequest {
    private Boolean approved;
    private String comment;
    /** 已勾选的验收项 ID；为空时沿用已保存的勾选 */
    private List<String> checks;
    /** 验收项未全部勾选时强制通过 */
    private Boolean force;
}
