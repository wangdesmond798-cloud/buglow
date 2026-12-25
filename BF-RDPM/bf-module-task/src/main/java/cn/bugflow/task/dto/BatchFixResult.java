package cn.bugflow.task.dto;

import cn.bugflow.task.entity.FixBatch;
import cn.bugflow.task.entity.FixBatchItem;
import lombok.Data;

import java.util.List;

/** 批量修复批次详情：批次头 + 各缺陷项 */
@Data
public class BatchFixResult {
    private FixBatch batch;
    private List<FixBatchItem> items;
}
