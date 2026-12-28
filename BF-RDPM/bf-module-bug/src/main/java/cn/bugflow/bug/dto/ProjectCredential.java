package cn.bugflow.bug.dto;

import lombok.Data;

/** 项目连接凭证（仅项目负责人/管理员可见，密码已解密用于编辑） */
@Data
public class ProjectCredential {
    private Long moduleId;
    private String issueUrl;
    private String issueAccount;
    private String issuePassword;
    private String configJson;
    /** 代码仓库地址（项目级配置） */
    private String repo;
    /** 默认基准分支（项目级配置） */
    private String defaultBranch;
    /** 本机 Git 工作副本绝对路径 */
    private String localPath;
    /** 项目 Agent 说明书 */
    private String agentInstructions;
    /** 项目默认 AI Provider 编码 */
    private String defaultProvider;
}
