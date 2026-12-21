package cn.bugflow.bug.dto;

import lombok.Data;

/** 项目入口页卡片：项目信息 + 缺陷统计 */
@Data
public class ProjectCard {
    private Long id;
    private String code;
    private String name;
    private String description;
    private Long deptId;
    private Long zentaoProductId;
    private String owner;
    /** 缺陷总数 */
    private Long bugCount;
    /** 未修复数（不含 FIXED / IGNORED / RESOLVED） */
    private Long openCount;
    /** 需求总数 */
    private Long requirementCount;
    /** 已完成需求数 */
    private Long requirementDoneCount;
}
