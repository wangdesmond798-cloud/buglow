-- =============================================================
-- BugFlow 增量升级脚本：禅道双维度状态（已解决/未解决 + 已确认/未确认）
-- 适用：已按 schema.sql 建立库的场景
-- 说明：禅道 bug 的「解决」与「确认」是两个独立维度：
--       resolve_status  SOLVED=已解决（有 resolution）/ UNSOLVED=未解决
--       confirm_status  CONFIRMED=已确认（confirmed=1）/ UNCONFIRMED=未确认
--       source_status_name 禅道中文状态名（已关闭/激活/已确认/过期Bug 等）
--       全幂等，可重复执行；历史数据按 source_status 回溯初始化
-- =============================================================

USE `bugflow`;

-- 1. bug 表增加双维度状态字段
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bug' AND COLUMN_NAME = 'resolve_status');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `bug` ADD COLUMN `resolve_status` VARCHAR(16) DEFAULT ''UNSOLVED'' COMMENT ''禅道解决维度：SOLVED=已解决 / UNSOLVED=未解决'' AFTER `source_status`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bug' AND COLUMN_NAME = 'confirm_status');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `bug` ADD COLUMN `confirm_status` VARCHAR(16) DEFAULT ''UNCONFIRMED'' COMMENT ''禅道确认维度：CONFIRMED=已确认 / UNCONFIRMED=未确认'' AFTER `resolve_status`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bug' AND COLUMN_NAME = 'source_status_name');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `bug` ADD COLUMN `source_status_name` VARCHAR(64) DEFAULT NULL COMMENT ''禅道中文状态名：已关闭/激活/已确认/过期Bug 等'' AFTER `confirm_status`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 历史数据回溯：按禅道原始英文状态初始化双维度
--    已解决（有 resolutions）：closed / resolved / delay / closed 等；未解决：active / confirmed
UPDATE `bug` SET `resolve_status` = 'SOLVED'
  WHERE `source_status` IN ('closed', 'resolved', 'delay', 'verified', 'tested');
UPDATE `bug` SET `resolve_status` = 'UNSOLVED'
  WHERE `source_status` IN ('active', 'confirmed', 'reopened', 'new') OR `resolve_status` IS NULL OR `resolve_status` = '';
UPDATE `bug` SET `confirm_status` = 'CONFIRMED'
  WHERE `source_status` IN ('closed', 'resolved', 'delay', 'confirmed', 'verified', 'tested');
UPDATE `bug` SET `confirm_status` = 'UNCONFIRMED'
  WHERE `confirm_status` IS NULL OR `confirm_status` = '';

-- 3. 中文状态名回溯
UPDATE `bug` SET `source_status_name` = CASE `source_status`
  WHEN 'closed' THEN '已关闭' WHEN 'resolved' THEN '已解决' WHEN 'delay' THEN '过期Bug'
  WHEN 'active' THEN '激活' WHEN 'confirmed' THEN '已确认' WHEN 'reopened' THEN '重新打开'
  ELSE `source_status` END
  WHERE `source_status_name` IS NULL OR `source_status_name` = '';

-- 4. 索引
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bug' AND INDEX_NAME = 'idx_resolve_status');
SET @sql = IF(@idx_exists = 0,
  'ALTER TABLE `bug` ADD KEY `idx_resolve_status` (`resolve_status`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @idx_exists = (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bug' AND INDEX_NAME = 'idx_confirm_status');
SET @sql = IF(@idx_exists = 0,
  'ALTER TABLE `bug` ADD KEY `idx_confirm_status` (`confirm_status`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. 校验
SELECT resolve_status, confirm_status, source_status_name, COUNT(*) AS cnt
  FROM `bug` GROUP BY resolve_status, confirm_status, source_status_name ORDER BY cnt DESC;
