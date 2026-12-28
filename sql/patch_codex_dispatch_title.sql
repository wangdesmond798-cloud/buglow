-- =============================================================
-- BugFlow 增量升级脚本：Codex 按标题业务模块分批派单
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_codex_dispatch_title.sql
-- 说明：全幂等，可重复执行。
--   1) codex_dispatch_plan 记录标题关键词与分组层级
--   2) codex_dispatch_item 记录从标题【】解析出的业务模块路径
-- =============================================================

USE `bugflow`;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = 'bugflow' AND TABLE_NAME = 'codex_dispatch_plan' AND COLUMN_NAME = 'title_keywords');
SET @s := IF(@c = 0,
    'ALTER TABLE `codex_dispatch_plan` ADD COLUMN `title_keywords` VARCHAR(500) DEFAULT NULL COMMENT ''标题关键词筛选条件'' AFTER `trigger_type`',
    'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = 'bugflow' AND TABLE_NAME = 'codex_dispatch_plan' AND COLUMN_NAME = 'title_level');
SET @s := IF(@c = 0,
    'ALTER TABLE `codex_dispatch_plan` ADD COLUMN `title_level` INT DEFAULT NULL COMMENT ''标题业务模块层级：0完整路径/1-3前N级'' AFTER `title_keywords`',
    'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = 'bugflow' AND TABLE_NAME = 'codex_dispatch_item' AND COLUMN_NAME = 'title_group');
SET @s := IF(@c = 0,
    'ALTER TABLE `codex_dispatch_item` ADD COLUMN `title_group` VARCHAR(255) DEFAULT NULL COMMENT ''标题【】内业务模块路径'' AFTER `module_name`',
    'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SHOW COLUMNS FROM `codex_dispatch_plan` LIKE 'title_%';
SHOW COLUMNS FROM `codex_dispatch_item` LIKE 'title_group';
