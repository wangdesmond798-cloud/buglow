-- ============================================================
-- Orca 多 Agent 编排接入（A 接法：BUGFLOW 主导，Orca 作为执行 Provider）
-- 幂等执行；仅新增 Provider 行与 fix_task.ai_provider 列，不影响既有任务与数据
-- ============================================================

CREATE TABLE IF NOT EXISTS `ai_provider` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `code` VARCHAR(32) NOT NULL COMMENT 'provider 编码：cursor/codex/deepseek/orca',
  `name` VARCHAR(64) NOT NULL COMMENT '显示名称',
  `type` VARCHAR(32) NOT NULL COMMENT '类型：cursor_bridge/cli/openai_compatible/orca_cli',
  `enabled` TINYINT NOT NULL DEFAULT 0 COMMENT '是否启用：1=启用，0=停用',
  `config_json` TEXT DEFAULT NULL COMMENT '配置 JSON（model/pythonPath/bridgeScript/command/agent/repo/timeoutSeconds 等）',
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
   '{"baseUrl":"https://api.deepseek.com","apiKey":"","model":"deepseek-chat","timeoutSeconds":600}',3),
  (4,'orca','Orca ADE','orca_cli',0,
   '{"command":"orca","agent":"auto","agentPool":["cursor","codex"],"coordinatorAgent":"codex","repo":"","worktreePrefix":"bugflow-fix","setup":"skip","timeoutSeconds":600}',4);

-- fix_task 记录本轮任务实际使用的 Provider，避免切换项目默认 AI 后历史任务续接错会话
SET @has_fix_task_ai_provider = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fix_task' AND COLUMN_NAME = 'ai_provider'
);
SET @ddl_fix_task_ai_provider = IF(@has_fix_task_ai_provider = 0,
  'ALTER TABLE `fix_task` ADD COLUMN `ai_provider` VARCHAR(32) DEFAULT NULL COMMENT ''本轮任务使用的 AI Provider 编码：cursor/orca；为空按历史任务处理为 cursor'' AFTER `chat_id`',
  'SELECT 1');
PREPARE stmt_fix_task_ai_provider FROM @ddl_fix_task_ai_provider;
EXECUTE stmt_fix_task_ai_provider;
DEALLOCATE PREPARE stmt_fix_task_ai_provider;

-- 确保 AI Provider 控制台菜单与角色授权存在（沿用 patch_ai_console.sql 的编码）
INSERT INTO `sys_menu` (`parent_id`,`name`,`code`,`type`,`path`,`icon`,`sort`,`visible`,`enabled`)
SELECT 5,'AI Provider','system:ai-provider:list','M','/system/ai-provider','MagicStick',6,1,1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `code` = 'system:ai-provider:list');

INSERT IGNORE INTO `sys_role_menu` (`role_id`,`menu_id`)
SELECT r.`id`, m.`id`
FROM `sys_role` r
JOIN `sys_menu` m ON m.`code` = 'system:ai-provider:list'
WHERE r.`code` IN ('admin','dev','manager');
