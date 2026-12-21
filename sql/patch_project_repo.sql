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

-- 3. project_module 增加 local_path（本机 Git 工作副本绝对路径）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'local_path');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `local_path` VARCHAR(512) DEFAULT NULL COMMENT ''本机 Git 工作副本绝对路径'' AFTER `default_branch`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. fix_task 增加 workspace（建任务时从项目配置带入）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fix_task' AND COLUMN_NAME = 'workspace');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `fix_task` ADD COLUMN `workspace` VARCHAR(512) DEFAULT NULL COMMENT ''本机 Git 工作副本绝对路径'' AFTER `repo`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. 示例数据：可按实际情况修改（留空表示不配置）
-- UPDATE `project_module` SET `repo` = 'https://github.com/wangdesmond798-cloud/buglow.git', `default_branch` = 'main', `local_path` = 'F:\\BUGFLOW' WHERE `code` = 'ORDER';

-- 6. 校验
SELECT id, code, name, `repo`, `default_branch`, `local_path` FROM `project_module` ORDER BY id;
