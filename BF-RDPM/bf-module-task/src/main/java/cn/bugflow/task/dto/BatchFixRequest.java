package cn.bugflow.task.dto;

import lombok.Data;

import java.util.List;

/** 批量修复请求 */
@Data
public class BatchFixRequest {
    /** 要修复的缺陷 ID 列表 */
    private List<Long> bugIds;
    /** 统一验收标准（可选，对所有缺陷生效） */
    private List<String> acceptance;
    /** 批次名称（可选） */
    private String name;
}
