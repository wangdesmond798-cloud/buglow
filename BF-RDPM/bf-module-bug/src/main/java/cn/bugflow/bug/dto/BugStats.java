package cn.bugflow.bug.dto;

import lombok.Data;

/** 缺陷列表顶部状态统计：禅道双维度，两维度独立、数字可重叠 */
@Data
public class BugStats {
    /** 已解决：resolve_status = SOLVED（禅道 resolution 非空） */
    private long resolved;
    /** 未解决：resolve_status = UNSOLVED（禅道 resolution 为空） */
    private long unresolved;
    /** 已确认：confirm_status = CONFIRMED（禅道 confirmed=1） */
    private long confirmed;
    /** 未确认：confirm_status = UNCONFIRMED（禅道 confirmed=0） */
    private long unconfirmed;
    /** 当前筛选条件下的总数 */
    private long total;
}
