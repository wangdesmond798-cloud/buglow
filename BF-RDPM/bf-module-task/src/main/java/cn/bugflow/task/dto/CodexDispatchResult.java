package cn.bugflow.task.dto;

import cn.bugflow.task.entity.CodexDispatchItem;
import cn.bugflow.task.entity.CodexDispatchPlan;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 派单计划详情 */
@Data
public class CodexDispatchResult {
    private CodexDispatchPlan plan;
    private List<CodexDispatchItem> items = new ArrayList<>();
}
