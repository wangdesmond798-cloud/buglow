-- =============================================================
-- BugFlow 增量升级脚本：AI 修复对话会话
-- 适用：已按 schema.sql 建立库的场景
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_fix_chat.sql
-- 说明：全幂等，可重复执行。
--   1) fix_task 增加 chat_id（Cursor 会话 UUID，用于多轮续接）
--   2) 新建 fix_chat_message 对话消息表（用户消息 / AI 回复 / 变更摘要落库）
-- =============================================================

USE `bugflow`;

-- 1. fix_task 增加 chat_id
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fix_task' AND COLUMN_NAME = 'chat_id');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `fix_task` ADD COLUMN `chat_id` VARCHAR(64) DEFAULT NULL COMMENT ''Cursor 会话 ID，用于多轮对话续接'' AFTER `work_branch`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 对话消息表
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

-- 3. 校验
SHOW COLUMNS FROM `fix_task` LIKE 'chat_id';
SHOW TABLES LIKE 'fix_chat_message';
