-- =============================================================
-- BugFlow · 禅道缺陷同步与 AI 修复闭环 —— 数据库建表脚本
-- 适用：MySQL 5.7 / 8.0（推荐 8.0），InnoDB，utf8mb4
-- 可在任意本地 MySQL 实例执行（3306 或自定义端口均可）
-- 执行方式：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u 你的账号 -p < sql/schema.sql
-- 说明：脚本会 CREATE DATABASE IF NOT EXISTS 并 USE，无需先手工建库
-- =============================================================

CREATE DATABASE IF NOT EXISTS `bugflow`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_general_ci;
USE `bugflow`;

-- -------------------------------------------------------------
-- 1. project_module 项目模块：禅道产品 → 本地模块的映射
--    一个模块对应页面上的一个 Bug 清单分组
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `project_module` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `code`              VARCHAR(64)  NOT NULL                COMMENT '模块编码，如 ORDER/PAY/USER',
  `name`              VARCHAR(128) NOT NULL                COMMENT '模块名称，如 订单服务',
  `description`       VARCHAR(512)     DEFAULT NULL        COMMENT '模块说明',
  `dept_id`           BIGINT           DEFAULT NULL        COMMENT '所属团队/部门 ID（sys_dept.id），NULL 表示不归属任何团队',
  `zentao_product_id` BIGINT           DEFAULT NULL        COMMENT '对应的禅道产品 ID（source_type=project 时为项目 ID）',
  `source_type`       VARCHAR(16)      DEFAULT 'product'   COMMENT '禅道同步维度：product=按产品 / project=按项目',
  `owner`             VARCHAR(64)      DEFAULT NULL        COMMENT '负责人',
  `enabled`           TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用：1启用 0停用',
  `issue_url`         VARCHAR(512)     DEFAULT NULL        COMMENT '问题记录地址（禅道 Base URL），为空回退全局配置',
  `issue_account`     VARCHAR(128)     DEFAULT NULL        COMMENT '问题记录系统账号',
  `issue_password`    VARCHAR(512)     DEFAULT NULL        COMMENT '问题记录系统密码（AES 加密）',
  `config_json`       TEXT             DEFAULT NULL        COMMENT '项目扩展配置 JSON（保留字段）',
  `repo`              VARCHAR(512)     DEFAULT NULL        COMMENT '代码仓库地址（项目级配置）',
  `default_branch`    VARCHAR(128)     DEFAULT NULL        COMMENT '默认基准分支，如 main/master',
  `local_path`        VARCHAR(512)     DEFAULT NULL        COMMENT '本机 Git 工作副本绝对路径',
  `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_code` (`code`),
  KEY `idx_enabled` (`enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目模块（禅道产品映射）';

-- -------------------------------------------------------------
-- 1.1 project_member 项目成员：负责人 OWNER / 普通成员 MEMBER
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `project_member` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id`  BIGINT       NOT NULL                COMMENT '项目 ID',
  `user_id`     BIGINT       NOT NULL                COMMENT '用户 ID',
  `role`        VARCHAR(16)  NOT NULL DEFAULT 'MEMBER' COMMENT 'OWNER 负责人 / MEMBER 普通成员',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_project_user` (`project_id`, `user_id`),
  KEY `idx_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目成员';

-- -------------------------------------------------------------
-- 2. bug 缺陷：从禅道同步过来的问题清单
--    幂等键 (source_system, source_bug_id) 保证重复同步不产生重复行
--    fix_status 枚举：PENDING / ASSIGNED / IGNORED / FIXING / RESOLVED / REVIEWING / FIXED
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `bug` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `module_id`     BIGINT       NOT NULL                COMMENT '所属项目模块 ID',
  `source_system` VARCHAR(32)  NOT NULL DEFAULT 'zentao' COMMENT '来源系统，如 zentao',
  `source_bug_id` BIGINT       NOT NULL                COMMENT '来源系统缺陷 ID',
  `title`         VARCHAR(512) NOT NULL                COMMENT '缺陷标题',
  `severity`      VARCHAR(32)      DEFAULT NULL        COMMENT '严重程度：致命/严重/一般/轻微',
  `priority`      VARCHAR(32)      DEFAULT NULL        COMMENT '优先级：高/中/低',
  `source_status` VARCHAR(64)      DEFAULT NULL        COMMENT '禅道原始状态：active/closed/confirmed/delay',
  `resolve_status` VARCHAR(16)     DEFAULT 'UNSOLVED'  COMMENT '禅道解决维度：SOLVED=已解决 / UNSOLVED=未解决',
  `confirm_status` VARCHAR(16)     DEFAULT 'UNCONFIRMED' COMMENT '禅道确认维度：CONFIRMED=已确认 / UNCONFIRMED=未确认',
  `source_status_name` VARCHAR(64) DEFAULT NULL        COMMENT '禅道中文状态名：已关闭/激活/已确认/过期Bug 等',
  `fix_status`    VARCHAR(32)  NOT NULL DEFAULT 'PENDING' COMMENT '本地修复状态：PENDING/ASSIGNED/IGNORED/FIXING/RESOLVED/REVIEWING/FIXED',
  `steps`         TEXT             DEFAULT NULL        COMMENT '复现步骤',
  `assignee`      VARCHAR(64)      DEFAULT NULL        COMMENT '禅道指派人',
  `changed_date`  DATETIME         DEFAULT NULL        COMMENT '禅道最后变更时间',
  `zentao_url`    VARCHAR(512)     DEFAULT NULL        COMMENT '禅道缺陷原链接',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_source` (`source_system`, `source_bug_id`),
  KEY `idx_module_id` (`module_id`),
  KEY `idx_fix_status` (`fix_status`),
  KEY `idx_resolve_status` (`resolve_status`),
  KEY `idx_confirm_status` (`confirm_status`),
  KEY `idx_changed_date` (`changed_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='缺陷清单（禅道同步）';

-- -------------------------------------------------------------
-- 2.1 requirement 项目需求：禅道 story 同步或手工维护
--     幂等键 (source_system, source_story_id)；手工录入 source_story_id 为空
--     status 枚举：DRAFT / REVIEWING / DEVELOPING / TESTING / DONE
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `requirement` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `module_id`       BIGINT       NOT NULL                COMMENT '所属项目模块 ID',
  `source_system`   VARCHAR(32)  NOT NULL DEFAULT 'zentao' COMMENT '来源系统：zentao / manual',
  `source_story_id` BIGINT           DEFAULT NULL        COMMENT '禅道需求 ID，手工录入为空',
  `title`           VARCHAR(512) NOT NULL                COMMENT '需求标题',
  `description`     TEXT             DEFAULT NULL        COMMENT '需求描述',
  `source_status`   VARCHAR(64)      DEFAULT NULL        COMMENT '禅道原始状态',
  `status`          VARCHAR(32)  NOT NULL DEFAULT 'DRAFT' COMMENT '本地状态：DRAFT/REVIEWING/DEVELOPING/TESTING/DONE',
  `priority`        VARCHAR(32)      DEFAULT NULL        COMMENT '优先级：高/中/低',
  `assignee`        VARCHAR(64)      DEFAULT NULL        COMMENT '负责人',
  `changed_date`    DATETIME         DEFAULT NULL        COMMENT '最后变更时间',
  `zentao_url`      VARCHAR(512)     DEFAULT NULL        COMMENT '禅道需求原链接',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_story_source` (`source_system`, `source_story_id`),
  KEY `idx_requirement_module` (`module_id`),
  KEY `idx_requirement_status` (`status`),
  KEY `idx_requirement_changed` (`changed_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目需求（禅道 story 同步/手工维护）';

-- -------------------------------------------------------------
-- 3. fix_task 修复任务：由缺陷指派给 AI 执行器
--    同一缺陷仅允许一条活跃任务（应用保证），幂等键 idempotency_key 唯一
--    status 枚举：CREATED / ASSIGNED / FIXING / REVIEWING / FIXED / PENDING
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `fix_task` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `bug_id`          BIGINT       NOT NULL                COMMENT '关联缺陷 ID',
  `idempotency_key` VARCHAR(128) NOT NULL                COMMENT '创建幂等键（唯一）',
  `repo`            VARCHAR(512)     DEFAULT NULL        COMMENT '目标代码仓库路径或地址',
  `workspace`       VARCHAR(512)     DEFAULT NULL        COMMENT '本机 Git 工作副本绝对路径，创建任务时从项目带入',
  `base_branch`     VARCHAR(128)     DEFAULT NULL        COMMENT '基线分支，默认 main',
  `work_branch`     VARCHAR(128)     DEFAULT NULL        COMMENT '修复工作分支',
  `chat_id`         VARCHAR(64)      DEFAULT NULL        COMMENT 'Cursor 会话 ID，用于多轮对话续接',
  `status`          VARCHAR(32)  NOT NULL DEFAULT 'CREATED' COMMENT '任务状态：CREATED/ASSIGNED/FIXING/REVIEWING/FIXED/PENDING',
  `assignee`        VARCHAR(64)      DEFAULT NULL        COMMENT '执行器标识，如 cursor-executor',
  `acceptance`      TEXT             DEFAULT NULL        COMMENT '验收标准（JSON 数组文本）',
  `timeout_at`      DATETIME         DEFAULT NULL        COMMENT '超时时间',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_idempotency` (`idempotency_key`),
  KEY `idx_bug_id` (`bug_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='修复任务';

-- -------------------------------------------------------------
-- 4. fix_result 修复结果：执行器回传的一次修复结论
--    幂等键保证重复回传不产生重复结果
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `fix_result` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_id`         BIGINT       NOT NULL                COMMENT '关联任务 ID',
  `idempotency_key` VARCHAR(128) NOT NULL                COMMENT '回传幂等键（唯一）',
  `commit_list`     TEXT             DEFAULT NULL        COMMENT '提交列表（JSON 文本）',
  `changed_files`   TEXT             DEFAULT NULL        COMMENT '变更文件列表（JSON 文本）',
  `test_summary`    TEXT             DEFAULT NULL        COMMENT '测试结论摘要（AI 修复说明可能较长）',
  `test_passed`     TINYINT(1)       DEFAULT NULL        COMMENT '测试是否通过：1通过 0未通过 NULL未测',
  `duration_ms`     BIGINT           DEFAULT NULL        COMMENT '执行耗时（毫秒）',
  `error_message`   TEXT             DEFAULT NULL        COMMENT '失败信息',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_idempotency` (`idempotency_key`),
  KEY `idx_task_id` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='修复结果';

-- -------------------------------------------------------------
-- 4b. fix_chat_message 对话消息：AI 修复过程的问答与变更摘要
--     用户可在同一 Cursor 会话中继续追加修改条件
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `fix_chat_message` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_id`         BIGINT       NOT NULL                COMMENT '关联修复任务 ID',
  `role`            VARCHAR(16)  NOT NULL                COMMENT '消息角色：USER / ASSISTANT / SYSTEM',
  `content`         TEXT                                 COMMENT '消息正文（用户补充要求 / AI 修复说明）',
  `changed_files`   TEXT                                 COMMENT '本轮变更文件列表',
  `exec_succeeded`  TINYINT(1)   NOT NULL DEFAULT 0       COMMENT '本轮 AI 是否执行成功',
  `error_message`   TEXT                                 COMMENT '本轮错误信息',
  `duration_ms`     BIGINT       DEFAULT NULL            COMMENT '本轮执行耗时（毫秒）',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_task_id` (`task_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 修复对话消息';

-- -------------------------------------------------------------
-- 5. sync_log 同步日志：每次禅道同步的统计与异常
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sync_log` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `started_at`   DATETIME         DEFAULT NULL        COMMENT '开始时间',
  `finished_at`  DATETIME         DEFAULT NULL        COMMENT '结束时间',
  `fetched`      INT              DEFAULT NULL        COMMENT '拉取条数',
  `inserted`     INT              DEFAULT NULL        COMMENT '新增条数',
  `updated_count` INT             DEFAULT NULL        COMMENT '更新条数',
  `skipped`      INT              DEFAULT NULL        COMMENT '跳过条数',
  `error`        TEXT             DEFAULT NULL        COMMENT '异常信息',
  `duration_ms`  BIGINT           DEFAULT NULL        COMMENT '耗时（毫秒）',
  PRIMARY KEY (`id`),
  KEY `idx_started_at` (`started_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='禅道同步日志';

-- -------------------------------------------------------------
-- 6. sys_user 系统用户：后台登录账号
--    密码使用 BCrypt 存储；空库启动时后端会自动创建默认管理员 admin / admin123
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_user` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username`      VARCHAR(64)  NOT NULL                COMMENT '登录账号',
  `password`      VARCHAR(128) NOT NULL                COMMENT '密码（BCrypt）',
  `nickname`      VARCHAR(64)      DEFAULT NULL        COMMENT '显示名称',
  `role`          VARCHAR(32)  NOT NULL DEFAULT 'user' COMMENT '角色：admin/user',
  `dept_id`       BIGINT           DEFAULT NULL        COMMENT '所属部门 ID',
  `phone`         VARCHAR(32)      DEFAULT NULL        COMMENT '手机号',
  `email`         VARCHAR(128)     DEFAULT NULL        COMMENT '邮箱',
  `theme`         TEXT             DEFAULT NULL        COMMENT '界面设计配置（JSON）',
  `enabled`       TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用：1启用 0停用',
  `last_login_at` DATETIME         DEFAULT NULL        COMMENT '最近登录时间',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  KEY `idx_enabled` (`enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户';

-- -------------------------------------------------------------
-- 6.1 sys_dept 部门：组织架构树
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_dept` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `parent_id`   BIGINT       NOT NULL DEFAULT 0      COMMENT '父部门 ID，0 为顶级',
  `name`        VARCHAR(64)  NOT NULL                COMMENT '部门名称',
  `code`        VARCHAR(64)      DEFAULT NULL        COMMENT '部门编码',
  `leader`      VARCHAR(64)      DEFAULT NULL        COMMENT '负责人',
  `sort`        INT              DEFAULT 0           COMMENT '排序',
  `enabled`     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='部门';

-- -------------------------------------------------------------
-- 6.2 sys_role 角色
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_role` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`        VARCHAR(64)  NOT NULL                COMMENT '角色名称',
  `code`        VARCHAR(64)  NOT NULL                COMMENT '角色编码（唯一）',
  `description` VARCHAR(256)     DEFAULT NULL        COMMENT '说明',
  `enabled`     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色';

-- -------------------------------------------------------------
-- 6.3 sys_menu 菜单：目录 / 菜单 / 按钮
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_menu` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `parent_id`   BIGINT       NOT NULL DEFAULT 0      COMMENT '父菜单 ID，0 为顶级',
  `name`        VARCHAR(64)  NOT NULL                COMMENT '菜单名称',
  `code`        VARCHAR(128)     DEFAULT NULL        COMMENT '权限标识，如 system:user:list',
  `type`        VARCHAR(8)   NOT NULL DEFAULT 'M'    COMMENT '类型：D目录 M菜单 B按钮',
  `path`        VARCHAR(256)     DEFAULT NULL        COMMENT '路由路径',
  `component`   VARCHAR(256)     DEFAULT NULL        COMMENT '前端组件路径',
  `icon`        VARCHAR(64)      DEFAULT NULL        COMMENT '图标名',
  `sort`        INT              DEFAULT 0           COMMENT '排序',
  `visible`     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否可见',
  `enabled`     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜单';

-- -------------------------------------------------------------
-- 6.4 sys_user_role 用户-角色关联
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_user_role` (
  `user_id`     BIGINT       NOT NULL                COMMENT '用户 ID',
  `role_id`     BIGINT       NOT NULL                COMMENT '角色 ID',
  PRIMARY KEY (`user_id`, `role_id`),
  KEY `idx_role` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户角色关联';

-- -------------------------------------------------------------
-- 6.5 sys_role_menu 角色-菜单关联
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_role_menu` (
  `role_id`     BIGINT       NOT NULL                COMMENT '角色 ID',
  `menu_id`     BIGINT       NOT NULL                COMMENT '菜单 ID',
  PRIMARY KEY (`role_id`, `menu_id`),
  KEY `idx_menu` (`menu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色菜单关联';

-- -------------------------------------------------------------
-- 6.5b sys_config 系统配置：组织默认主题等键值
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_config` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_key`   VARCHAR(64)  NOT NULL                COMMENT '配置键',
  `config_value` MEDIUMTEXT       DEFAULT NULL        COMMENT '配置值（JSON/文本）',
  `remark`       VARCHAR(255)     DEFAULT NULL        COMMENT '备注',
  `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_config_key` (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统配置';

-- -------------------------------------------------------------
-- 6.6 sys_notify_template 消息模板：站内信/消息提醒（迁移自 WH）
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_notify_template` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`        VARCHAR(64)  NOT NULL                COMMENT '模板名称',
  `code`        VARCHAR(64)  NOT NULL                COMMENT '模板编码',
  `type`        TINYINT      NOT NULL DEFAULT 1      COMMENT '1系统通知 2业务提醒 3公告',
  `nickname`    VARCHAR(64)      DEFAULT '系统'      COMMENT '发送人名称',
  `content`     VARCHAR(2048) NOT NULL               COMMENT '模板内容，支持 ${key} 占位符',
  `status`      TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '1启用 0停用',
  `remark`      VARCHAR(256)     DEFAULT NULL        COMMENT '备注',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_notify_template_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='消息提醒模板';

-- -------------------------------------------------------------
-- 6.7 sys_notify_message 站内信消息
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_notify_message` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`           BIGINT       NOT NULL                COMMENT '接收用户 ID',
  `user_type`         TINYINT      NOT NULL DEFAULT 1      COMMENT '用户类型，1后台用户',
  `template_code`     VARCHAR(64)      DEFAULT NULL        COMMENT '模板编码',
  `template_nickname` VARCHAR(64)      DEFAULT NULL        COMMENT '发送人名称',
  `template_content`  VARCHAR(2048) NOT NULL               COMMENT '消息内容',
  `template_params`   TEXT             DEFAULT NULL        COMMENT '模板参数 JSON',
  `template_type`     TINYINT          DEFAULT 1           COMMENT '消息类型',
  `read_status`       TINYINT(1)   NOT NULL DEFAULT 0      COMMENT '1已读 0未读',
  `read_time`         DATETIME         DEFAULT NULL        COMMENT '阅读时间',
  `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_notify_user` (`user_id`, `read_status`),
  KEY `idx_notify_code` (`template_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内信消息';

-- -------------------------------------------------------------
-- 6.8 infra_job 定时任务定义（Spring TaskScheduler，兼容 Quartz CRON）
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `infra_job` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`            VARCHAR(64)  NOT NULL                COMMENT '任务名称',
  `status`          TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '1正常 0暂停',
  `handler_name`    VARCHAR(128) NOT NULL                COMMENT '处理器名称',
  `handler_param`   VARCHAR(512)     DEFAULT NULL        COMMENT '处理器参数',
  `cron_expression` VARCHAR(64)  NOT NULL                COMMENT 'CRON 表达式',
  `retry_count`     INT          NOT NULL DEFAULT 0      COMMENT '失败重试次数',
  `retry_interval`  INT          NOT NULL DEFAULT 0      COMMENT '重试间隔，毫秒',
  `monitor_timeout` INT              DEFAULT NULL        COMMENT '监控超时，毫秒',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_job_status` (`status`),
  KEY `idx_job_handler` (`handler_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定时任务';

-- -------------------------------------------------------------
-- 6.9 infra_job_log 定时任务执行日志
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `infra_job_log` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `job_id`        BIGINT       NOT NULL                COMMENT '任务 ID',
  `handler_name`  VARCHAR(128)     DEFAULT NULL        COMMENT '处理器名称',
  `handler_param` VARCHAR(512)     DEFAULT NULL        COMMENT '处理器参数',
  `execute_index` INT          NOT NULL DEFAULT 1      COMMENT '第几次执行（含重试）',
  `begin_time`    DATETIME         DEFAULT NULL        COMMENT '开始时间',
  `end_time`      DATETIME         DEFAULT NULL        COMMENT '结束时间',
  `duration`      INT              DEFAULT NULL        COMMENT '耗时，毫秒',
  `status`        TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '1成功 0失败',
  `result`        TEXT             DEFAULT NULL        COMMENT '执行结果或异常堆栈',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_job_log_job` (`job_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定时任务执行日志';

-- -------------------------------------------------------------
-- 7. audit_log 审计日志：关键操作留痕
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `audit_log` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `actor`       VARCHAR(64)      DEFAULT NULL        COMMENT '操作者',
  `action`      VARCHAR(128)     DEFAULT NULL        COMMENT '动作，如 TASK_CREATE/TASK_REVIEW',
  `target_type` VARCHAR(64)      DEFAULT NULL        COMMENT '目标类型，如 bug/task',
  `target_id`   BIGINT           DEFAULT NULL        COMMENT '目标 ID',
  `detail`      TEXT             DEFAULT NULL        COMMENT '详情',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_created_at` (`created_at`),
  KEY `idx_target` (`target_type`, `target_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审计日志';

-- =============================================================
-- 示例数据：3 个项目模块 + 6 条缺陷 + 4 条需求
-- 说明：重复执行本脚本不会因示例数据报主键冲突（使用 INSERT IGNORE + 固定 ID）
-- =============================================================
INSERT IGNORE INTO `project_module` (`id`,`code`,`name`,`description`,`dept_id`,`zentao_product_id`,`owner`,`enabled`) VALUES
  (1,'ORDER','订单服务','订单相关的缺陷与修复',2,1,'张三',1),
  (2,'PAY','支付服务','支付与回调相关缺陷',2,2,'李四',1),
  (3,'USER','用户中心','账号与用户资料相关缺陷',3,3,'王五',1);

INSERT IGNORE INTO `bug`
  (`id`,`module_id`,`source_system`,`source_bug_id`,`title`,`severity`,`priority`,`source_status`,`fix_status`,`steps`,`assignee`,`changed_date`,`zentao_url`) VALUES
  (101,1,'zentao',1201,'提交订单时空指针异常','严重','高','active','PENDING','1. 进入下单页\n2. 选择商品提交\n3. 空指针异常','张三','2026-12-18 09:30:00','zentao://bug/1201'),
  (102,1,'zentao',1202,'订单列表分页跳转后筛选条件丢失','一般','中','active','PENDING','1. 设置筛选\n2. 跳到第2页\n3. 筛选丢失','张三','2026-12-17 16:20:00','zentao://bug/1202'),
  (103,2,'zentao',1301,'支付回调重复通知导致重复入账','致命','高','active','PENDING','1. 发起支付\n2. 多次回调\n3. 重复入账','李四','2026-12-18 08:10:00','zentao://bug/1301'),
  (104,2,'zentao',1302,'对账文件下载中文名乱码','一般','低','resolved','PENDING','1. 下载对账文件\n2. 文件名乱码','李四','2026-12-16 11:05:00','zentao://bug/1302'),
  (105,3,'zentao',1401,'修改手机号后旧验证码仍可使用','严重','高','active','PENDING','1. 修改手机号\n2. 使用旧验证码\n3. 验证通过','王五','2026-12-15 14:45:00','zentao://bug/1401'),
  (106,3,'zentao',1402,'用户头像上传超过 2MB 无提示','轻微','低','active','PENDING','1. 上传 3MB 图片\n2. 无大小提示','王五','2026-12-14 10:00:00','zentao://bug/1402');

INSERT IGNORE INTO `requirement`
  (`id`,`module_id`,`source_system`,`source_story_id`,`title`,`description`,`source_status`,`status`,`priority`,`assignee`,`changed_date`,`zentao_url`) VALUES
  (301,1,'zentao',2201,'支持购物车批量下单','一次提交多个商品，复用同一收货地址','active','DEVELOPING','高','张三','2026-12-18 10:00:00','zentao://story/2201'),
  (302,1,'zentao',2202,'订单导出增加时间范围筛选','按创建时间导出订单明细','reviewed','REVIEWING','中','张三','2026-12-17 15:30:00','zentao://story/2202'),
  (303,2,'zentao',2301,'接入新的支付渠道对账文件','支持渠道对账文件自动下载与解析','draft','DRAFT','中','李四','2026-12-16 09:00:00','zentao://story/2301'),
  (304,3,'zentao',2401,'用户资料支持多邮箱绑定','绑定后可用于登录与找回密码','closed','DONE','低','王五','2026-12-15 18:00:00','zentao://story/2401');

-- 系统管理初始数据：角色 / 部门 / 菜单（幂等）
INSERT IGNORE INTO `sys_role` (`id`,`name`,`code`,`description`,`enabled`) VALUES
  (1,'管理员','admin','系统管理员，拥有全部权限',1),
  (2,'普通用户','user','普通用户，按授权访问菜单',1),
  (3,'项目负责人','manager','可新增项目、维护项目配置与项目成员',1);

-- 示例用户：密码均为 admin123（BCrypt）；admin 不归属部门（可见全部项目），dev/ops 分别属于研发中心/运营中心
INSERT IGNORE INTO `sys_user` (`id`,`username`,`password`,`nickname`,`role`,`dept_id`,`enabled`,`created_at`,`updated_at`) VALUES
  (1,'admin','$2a$10$QW4szZcJ7oUFQP8OqbMr1.NNFMymMvh/qXcERCfMHuhmVK.nI7R/m','管理员','admin',NULL,1,NOW(),NOW()),
  (2,'dev','$2a$10$QW4szZcJ7oUFQP8OqbMr1.NNFMymMvh/qXcERCfMHuhmVK.nI7R/m','研发成员','user',2,1,NOW(),NOW()),
  (3,'ops','$2a$10$QW4szZcJ7oUFQP8OqbMr1.NNFMymMvh/qXcERCfMHuhmVK.nI7R/m','运营成员','user',3,1,NOW(),NOW()),
  (4,'leader','$2a$10$QW4szZcJ7oUFQP8OqbMr1.NNFMymMvh/qXcERCfMHuhmVK.nI7R/m','项目负责人','manager',2,1,NOW(),NOW());

INSERT IGNORE INTO `sys_dept` (`id`,`parent_id`,`name`,`code`,`leader`,`sort`,`enabled`) VALUES
  (1,0,'总公司','ROOT','',0,1),
  (2,1,'研发中心','RD','张三',1,1),
  (3,1,'运营中心','OP','李四',2,1);

INSERT IGNORE INTO `sys_menu` (`id`,`parent_id`,`name`,`code`,`type`,`path`,`icon`,`sort`,`visible`,`enabled`) VALUES
  (1,0,'缺陷管理','','D','/bugs','List',1,1,1),
  (2,1,'我的项目','bug:project:list','M','/projects','Grid',1,1,1),
  (15,1,'需求清单','bug:requirement:list','M','/requirements','Document',2,1,1),
  (3,0,'任务中心','','D','/tasks','Setting',2,1,1),
  (4,3,'任务列表','task:list','M','/tasks','Tickets',1,1,1),
  (5,0,'系统管理','','D','/system','UserFilled',3,1,1),
  (6,5,'用户管理','system:user:list','M','/system/user','User',1,1,1),
  (7,5,'角色管理','system:role:list','M','/system/role','Avatar',2,1,1),
  (8,5,'菜单管理','system:menu:list','M','/system/menu','Menu',3,1,1),
  (9,5,'部门管理','system:dept:list','M','/system/dept','OfficeBuilding',4,1,1),
  (10,0,'系统配置','system:settings:list','M','/settings','Tools',4,1,1),
  (11,5,'外观与列表','system:theme:list','M','/system/theme','Brush',5,1,1),
  (13,5,'消息提醒','system:notify:list','M','/system/notify','Bell',7,1,1),
  (14,5,'定时任务','infra:job:list','M','/system/job','Clock',8,1,1);

-- 角色绑定：admin→管理员，dev/ops→普通用户，leader→项目负责人
INSERT IGNORE INTO `sys_user_role` (`user_id`,`role_id`) VALUES (1,1),(2,2),(3,2),(4,3);

-- 项目成员：leader 负责订单服务，并参与支付服务
INSERT IGNORE INTO `project_member` (`project_id`,`user_id`,`role`) VALUES
  (1,4,'OWNER'), (2,4,'MEMBER');
-- admin 角色授权全部菜单；普通用户授权项目入口、任务中心与个性化设置
INSERT IGNORE INTO `sys_role_menu` (`role_id`,`menu_id`) VALUES
  (1,1),(1,2),(1,3),(1,4),(1,5),(1,6),(1,7),(1,8),(1,9),(1,10),(1,11),(1,12),(1,13),(1,14),(1,15),
  (2,1),(2,2),(2,3),(2,4),(2,11),(2,12),(2,13),(2,15),
  (3,1),(3,2),(3,3),(3,4),(3,10),(3,11),(3,12),(3,13),(3,15);

-- 消息模板与示例定时任务（默认暂停，避免导入后立即发送通知）
INSERT IGNORE INTO `sys_notify_template` (`id`,`name`,`code`,`type`,`nickname`,`content`,`status`,`remark`) VALUES
  (1,'待修复缺陷提醒','PENDING_BUG_REMIND',1,'BugFlow','当前共有 ${count} 条待修复缺陷，请及时处理。',1,'定时任务每日提醒'),
  (2,'修复任务超时','FIX_TASK_TIMEOUT',2,'BugFlow','有 ${count} 条修复任务已超时并退回待处理，请重新指派。',1,'超时巡检任务使用');

INSERT IGNORE INTO `infra_job` (`id`,`name`,`status`,`handler_name`,`handler_param`,`cron_expression`,`retry_count`,`retry_interval`) VALUES
  (1,'禅道缺陷同步',0,'zentaoSyncJob','','0 0/15 * * * ?',1,1000),
  (2,'待修复缺陷提醒',0,'pendingBugNotifyJob','','0 0 9 * * ?',0,0),
  (3,'修复任务超时巡检',0,'fixTaskTimeoutJob','','0 0/30 * * * ?',1,1000);

-- 自增主键推进到示例数据之后，避免新增记录主键冲突
ALTER TABLE `project_module` AUTO_INCREMENT=4;
ALTER TABLE `bug` AUTO_INCREMENT=107;
ALTER TABLE `sys_role` AUTO_INCREMENT=4;
ALTER TABLE `sys_dept` AUTO_INCREMENT=4;
ALTER TABLE `sys_user` AUTO_INCREMENT=5;
ALTER TABLE `project_member` AUTO_INCREMENT=3;
ALTER TABLE `sys_menu` AUTO_INCREMENT=17;
ALTER TABLE `requirement` AUTO_INCREMENT=305;
ALTER TABLE `sys_notify_template` AUTO_INCREMENT=3;
ALTER TABLE `infra_job` AUTO_INCREMENT=4;

-- =============================================================
-- 完成。用以下语句核对：
--   SHOW TABLES;
--   SELECT COUNT(*) FROM project_module;  -- 应为 3
--   SELECT COUNT(*) FROM bug;             -- 应为 6
--   SELECT COUNT(*) FROM project_member;  -- 应为 2
--   SHOW CREATE TABLE sys_user;           -- 系统用户表（默认管理员由后端首次启动写入）
--   SELECT COUNT(*) FROM sys_role;        -- 应为 3
--   SELECT COUNT(*) FROM sys_menu;        -- 应为 15
--   SELECT COUNT(*) FROM sys_dept;        -- 应为 3
-- =============================================================
