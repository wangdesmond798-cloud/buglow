-- =============================================================
-- BugFlow 增量升级脚本：消息提醒 + 定时任务（迁移自 WH 系统功能）
-- 适用：已按 schema.sql / patch_sys_user.sql / patch_project_team.sql 建好的库
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_notify_job.sql
-- 说明：全部使用 IF NOT EXISTS / NOT EXISTS 写法，可重复执行
-- =============================================================
USE `bugflow`;

-- 1. 消息模板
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

-- 2. 站内信消息
CREATE TABLE IF NOT EXISTS `sys_notify_message` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`          BIGINT       NOT NULL                COMMENT '接收用户 ID',
  `user_type`        TINYINT      NOT NULL DEFAULT 1      COMMENT '用户类型，1后台用户',
  `template_code`    VARCHAR(64)      DEFAULT NULL        COMMENT '模板编码',
  `template_nickname` VARCHAR(64)     DEFAULT NULL        COMMENT '发送人名称',
  `template_content` VARCHAR(2048) NOT NULL               COMMENT '消息内容',
  `template_params`  TEXT             DEFAULT NULL        COMMENT '模板参数 JSON',
  `template_type`    TINYINT          DEFAULT 1           COMMENT '消息类型',
  `read_status`      TINYINT(1)   NOT NULL DEFAULT 0      COMMENT '1已读 0未读',
  `read_time`        DATETIME         DEFAULT NULL        COMMENT '阅读时间',
  `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_notify_user` (`user_id`, `read_status`),
  KEY `idx_notify_code` (`template_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内信消息';

-- 3. 定时任务定义
CREATE TABLE IF NOT EXISTS `infra_job` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`            VARCHAR(64)  NOT NULL                COMMENT '任务名称',
  `status`          TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '1正常 0暂停',
  `handler_name`    VARCHAR(128) NOT NULL                COMMENT '处理器名称',
  `handler_param`   VARCHAR(512)     DEFAULT NULL        COMMENT '处理器参数',
  `cron_expression` VARCHAR(64)  NOT NULL                COMMENT 'CRON 表达式（兼容 Quartz 7 段）',
  `retry_count`     INT          NOT NULL DEFAULT 0      COMMENT '失败重试次数',
  `retry_interval`  INT          NOT NULL DEFAULT 0      COMMENT '重试间隔，毫秒',
  `monitor_timeout` INT              DEFAULT NULL        COMMENT '监控超时时间，毫秒',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_job_status` (`status`),
  KEY `idx_job_handler` (`handler_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定时任务';

-- 4. 定时任务执行日志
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

-- 5. 菜单：系统管理下新增「消息提醒」「定时任务」，幂等按 code 判断
INSERT INTO `sys_menu`
  (`parent_id`,`name`,`code`,`type`,`path`,`icon`,`sort`,`visible`,`enabled`)
SELECT 5, '消息提醒', 'system:notify:list', 'M', '/system/notify', 'Bell', 7, 1, 1
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `code` = 'system:notify:list');

INSERT INTO `sys_menu`
  (`parent_id`,`name`,`code`,`type`,`path`,`icon`,`sort`,`visible`,`enabled`)
SELECT 5, '定时任务', 'infra:job:list', 'M', '/system/job', 'Clock', 8, 1, 1
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `code` = 'infra:job:list');

-- 6. 角色授权：管理员可见全部；普通用户仅可见消息提醒（查看自己的消息）
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.id, m.id
FROM `sys_role` r
JOIN `sys_menu` m ON m.code IN ('system:notify:list', 'infra:job:list')
WHERE r.code = 'admin';

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.id, m.id
FROM `sys_role` r
JOIN `sys_menu` m ON m.code = 'system:notify:list'
WHERE r.code = 'user';

-- 7. 内置消息模板
INSERT INTO `sys_notify_template` (`name`,`code`,`type`,`nickname`,`content`,`status`,`remark`)
SELECT '待修复缺陷提醒', 'PENDING_BUG_REMIND', 1, 'BugFlow', '当前共有 ${count} 条待修复缺陷，请及时处理。', 1, '定时任务每日提醒'
WHERE NOT EXISTS (SELECT 1 FROM `sys_notify_template` WHERE `code` = 'PENDING_BUG_REMIND');

INSERT INTO `sys_notify_template` (`name`,`code`,`type`,`nickname`,`content`,`status`,`remark`)
SELECT '修复任务超时', 'FIX_TASK_TIMEOUT', 2, 'BugFlow', '有 ${count} 条修复任务已超时并退回待处理，请重新指派。', 1, '超时巡检任务使用'
WHERE NOT EXISTS (SELECT 1 FROM `sys_notify_template` WHERE `code` = 'FIX_TASK_TIMEOUT');

-- 8. 示例定时任务（默认暂停，避免升级后立刻发送通知；需要时在页面开启）
INSERT INTO `infra_job` (`name`,`status`,`handler_name`,`handler_param`,`cron_expression`,`retry_count`,`retry_interval`)
SELECT '禅道缺陷同步', 0, 'zentaoSyncJob', '', '0 0/15 * * * ?', 1, 1000
WHERE NOT EXISTS (SELECT 1 FROM `infra_job` WHERE `name` = '禅道缺陷同步');

INSERT INTO `infra_job` (`name`,`status`,`handler_name`,`handler_param`,`cron_expression`,`retry_count`,`retry_interval`)
SELECT '待修复缺陷提醒', 0, 'pendingBugNotifyJob', '', '0 0 9 * * ?', 0, 0
WHERE NOT EXISTS (SELECT 1 FROM `infra_job` WHERE `name` = '待修复缺陷提醒');

INSERT INTO `infra_job` (`name`,`status`,`handler_name`,`handler_param`,`cron_expression`,`retry_count`,`retry_interval`)
SELECT '修复任务超时巡检', 0, 'fixTaskTimeoutJob', '', '0 0/30 * * * ?', 1, 1000
WHERE NOT EXISTS (SELECT 1 FROM `infra_job` WHERE `name` = '修复任务超时巡检');

-- 完成。核对：
--   SHOW TABLES LIKE '%notify%';
--   SHOW TABLES LIKE 'infra_job%';
--   SELECT id,name,path FROM sys_menu WHERE code IN ('system:notify:list','infra:job:list');
--   SELECT id,name,status,handler_name FROM infra_job;
