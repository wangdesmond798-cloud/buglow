-- ============================================================
-- AI Provider 控制台 + 项目 Agent 说明书 / 默认 AI 配置
-- 幂等执行；仅新增表与列，不影响既有数据
-- ============================================================

CREATE TABLE IF NOT EXISTS `ai_provider` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `code` VARCHAR(32) NOT NULL COMMENT 'provider 编码：cursor/codex/deepseek',
  `name` VARCHAR(64) NOT NULL COMMENT '显示名称',
  `type` VARCHAR(32) NOT NULL COMMENT '类型：cursor_bridge/cli/openai_compatible',
  `enabled` TINYINT NOT NULL DEFAULT 0 COMMENT '是否启用：1=启用，0=停用',
  `config_json` TEXT DEFAULT NULL COMMENT '配置 JSON（model/pythonPath/bridgeScript/timeoutSeconds/autoRetryMax 等）',
  `sort` INT NOT NULL DEFAULT 0,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_provider_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI Provider 配置（本机路径字段可被本机环境变量覆盖）';

INSERT IGNORE INTO `ai_provider` (`id`,`code`,`name`,`type`,`enabled`,`config_json`,`sort`) VALUES
  (1,'cursor','Cursor Agent','cursor_bridge',1,
   '{"model":"composer-2.5","timeoutSeconds":600,"autoRetryMax":1}',1),
  (2,'codex','OpenAI Codex (reserved)','cli',0,
   '{"command":"codex","model":"","timeoutSeconds":600}',2),
  (3,'deepseek','DeepSeek (reserved)','openai_compatible',0,
   '{"baseUrl":"https://api.deepseek.com","apiKey":"","model":"deepseek-chat","timeoutSeconds":600}',3);

-- 项目级 Agent 说明书与默认 AI Provider（共享配置；本机路径仍由本机后端环境变量决定）
-- 条件式加列，重复执行不会报 Duplicate column name
SET @has_ai_instructions = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'agent_instructions'
);
SET @ddl_ai_instructions = IF(@has_ai_instructions = 0,
  'ALTER TABLE `project_module` ADD COLUMN `agent_instructions` TEXT DEFAULT NULL COMMENT ''Agent 说明书：AI 执行时读取并严格遵守，如：不允许修改公共类''',
  'SELECT 1');
PREPARE stmt_ai_instructions FROM @ddl_ai_instructions;
EXECUTE stmt_ai_instructions;
DEALLOCATE PREPARE stmt_ai_instructions;

SET @has_default_provider = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'default_provider'
);
SET @ddl_default_provider = IF(@has_default_provider = 0,
  'ALTER TABLE `project_module` ADD COLUMN `default_provider` VARCHAR(32) DEFAULT NULL COMMENT ''项目默认 AI Provider 编码，如 cursor；为空时用全局默认''',
  'SELECT 1');
PREPARE stmt_default_provider FROM @ddl_default_provider;
EXECUTE stmt_default_provider;
DEALLOCATE PREPARE stmt_default_provider;

-- AI Provider 控制台菜单（按 code 判重，避免 ID 与既有菜单冲突）
INSERT INTO `sys_menu` (`parent_id`,`name`,`code`,`type`,`path`,`icon`,`sort`,`visible`,`enabled`)
SELECT 5,'AI Provider','system:ai-provider:list','M','/system/ai-provider','MagicStick',6,1,1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `code` = 'system:ai-provider:list');

INSERT IGNORE INTO `sys_role_menu` (`role_id`,`menu_id`)
SELECT r.`id`, m.`id`
FROM `sys_role` r
JOIN `sys_menu` m ON m.`code` = 'system:ai-provider:list'
WHERE r.`code` IN ('admin','dev','manager');
