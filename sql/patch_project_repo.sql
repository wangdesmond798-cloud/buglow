-- =============================================================
-- BugFlow 增量升级脚本：项目级代码仓库配置
-- 适用：已按 schema.sql 建立库的场景
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_project_repo.sql
-- 说明：代码仓库从「缺陷建任务」上移到「项目配置」，全幂等，可重复执行
-- =============================================================

USE `bugflow`;

-- 1. project_module 增加 repo（代码仓库地址）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'repo');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `repo` VARCHAR(512) DEFAULT NULL COMMENT ''代码仓库地址（项目级配置）'' AFTER `config_json`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. project_module 增加 default_branch（默认基准分支）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'default_branch');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `default_branch` VARCHAR(128) DEFAULT NULL COMMENT ''默认基准分支，如 main/master'' AFTER `repo`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. 示例数据：可按实际情况修改（留空表示不配置）
-- UPDATE `project_module` SET `repo` = 'team/order-service', `default_branch` = 'main' WHERE `code` = 'ORDER';

-- 4. 校验
SELECT id, code, name, `repo`, `default_branch` FROM `project_module` ORDER BY id;
