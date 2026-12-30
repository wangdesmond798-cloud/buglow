-- =============================================================
-- BugFlow 增量升级脚本：用户级本地工作副本 + 远程执行代理
-- 执行：mysql --default-character-set=utf8mb4 -h 124.220.67.192 -P 3306 -u bugflow -p bugflow < sql/patch_user_workspace.sql
-- 说明：全幂等，可重复执行。
--   user_workspace 每个账号为每个项目配置自己的本机工作副本路径与代理心跳
--   agent_command 后端与同事电脑代理之间的修复/对话执行队列
-- 无需重启前端；后端新增接口需重启 8080 服务。
-- =============================================================

USE `bugflow`;

CREATE TABLE IF NOT EXISTS `user_workspace` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`         BIGINT       NOT NULL                COMMENT '账号 ID（sys_user.id）',
  `module_id`       BIGINT       NOT NULL                COMMENT '项目 ID（project_module.id）',
  `local_path`      VARCHAR(512) NOT NULL                COMMENT '该账号在本机的代码工作副本绝对路径',
  `machine_name`    VARCHAR(128) DEFAULT NULL            COMMENT '代理所在机器名',
  `last_heartbeat`  DATETIME     DEFAULT NULL            COMMENT '代理最后心跳时间',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_module` (`user_id`, `module_id`),
  KEY `idx_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户级本机工作副本配置';

CREATE TABLE IF NOT EXISTS `agent_command` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`         BIGINT       NOT NULL                COMMENT '目标账号 ID',
  `module_id`       BIGINT       DEFAULT NULL            COMMENT '项目 ID',
  `kind`            VARCHAR(16)  NOT NULL DEFAULT 'FIX'  COMMENT 'FIX=执行修复 / CHAT=对话追问',
  `task_id`         BIGINT       NOT NULL                COMMENT '修复任务 ID',
  `chat_message_id` BIGINT       DEFAULT NULL            COMMENT '关联对话消息 ID',
  `workspace`       VARCHAR(512) NOT NULL                COMMENT '执行代理本机的工作副本目录',
  `prompt`          MEDIUMTEXT                           COMMENT '发送给 Cursor 的提示词',
  `chat_id`         VARCHAR(128) DEFAULT NULL            COMMENT 'Cursor 会话 ID（追问时 --resume）',
  `status`          VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/SUCCESS/FAILED',
  `output`          MEDIUMTEXT                           COMMENT 'Cursor 输出',
  `error_message`   VARCHAR(1000) DEFAULT NULL           COMMENT '执行错误说明',
  `duration_ms`     BIGINT       DEFAULT NULL            COMMENT '执行耗时毫秒',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `started_at`      DATETIME     DEFAULT NULL            COMMENT '代理开始时间',
  `finished_at`     DATETIME     DEFAULT NULL            COMMENT '代理完成时间',
  PRIMARY KEY (`id`),
  KEY `idx_agent_poll` (`user_id`, `status`, `id`),
  KEY `idx_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本机代理执行队列';

SHOW TABLES LIKE 'user_workspace';
SHOW TABLES LIKE 'agent_command';
