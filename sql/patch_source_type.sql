-- =============================================================
-- BugFlow 增量升级脚本：禅道同步维度（产品 / 项目）
-- 适用：已按 schema.sql 建立库的场景
-- 说明：禅道 bug 可能挂在「项目」维度（/projects/{id}/bugs）而非「产品」维度；
--       增加 source_type 区分，product=按产品（默认），project=按项目。
--       全幂等，可重复执行
-- =============================================================

USE `bugflow`;

-- 1. project_module 增加同步维度字段
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'source_type');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `source_type` VARCHAR(16) DEFAULT ''product'' COMMENT ''禅道同步维度：product=按产品 / project=按项目'' AFTER `zentao_product_id`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 历史数据默认产品维度
UPDATE `project_module` SET `source_type` = 'product' WHERE `source_type` IS NULL OR `source_type` = '';

-- 3. 示例：把「恩菲项目」设为按项目维度同步（其禅道 ID 1693 是项目 ID）
-- UPDATE `project_module` SET `source_type` = 'project', `zentao_product_id` = 1693 WHERE `code` = 'NF';

-- 4. 校验
SELECT id, code, name, zentao_product_id, source_type FROM `project_module` ORDER BY id;
