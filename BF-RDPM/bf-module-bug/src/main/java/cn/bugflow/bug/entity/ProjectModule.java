package cn.bugflow.bug.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("project_module")
public class ProjectModule {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String code;
    private String name;
    private String description;
    /** 所属团队/部门 ID，NULL 表示不归属任何团队（仅管理员可见） */
    private Long deptId;
    private Long zentaoProductId;
    /** 禅道同步维度：product（按产品，默认）/ project（按项目，bug 挂在 project 下时用） */
    private String sourceType;
    private String owner;
    private Integer enabled;
    /** 问题记录系统地址（禅道 Base URL）；为空时回退到全局 ZENTAO_BASE_URL */
    private String issueUrl;
    /** 问题记录系统账号；为空时回退到全局 ZENTAO_ACCOUNT */
    private String issueAccount;
    /** 问题记录系统密码，AES 加密存储；列表查询不返回 */
    @TableField(select = false)
    private String issuePassword;
    /** 项目扩展配置（JSON 字符串，保留字段） */
    private String configJson;
    /** 代码仓库地址，如 team/order-service 或 https://git.example.com/team/order-service.git */
    private String repo;
    /** 默认基准分支，如 main/master；建任务时自动取此值 */
    private String defaultBranch;
    /** 本机 Git 工作副本绝对路径，AI 执行器以此作为工作目录 */
    private String localPath;
    /** 项目 Agent 说明书：AI 执行时读取并严格遵守（如：不允许修改公共类、不允许直接修改数据库） */
    private String agentInstructions;
    /** 项目默认 AI Provider 编码（如 cursor）；为空则使用全局默认 */
    private String defaultProvider;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
