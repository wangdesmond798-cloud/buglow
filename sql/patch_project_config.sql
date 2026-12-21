-- =============================================================
-- BugFlow 增量升级脚本：项目负责人 + 项目配置/凭证 + 项目成员
-- 适用：已按 schema.sql 建立库的场景
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_project_config.sql
-- 说明：全部使用幂等写法，可重复执行
-- =============================================================

USE `bugflow`;

-- 1. project_module 增加项目级配置列（已存在则跳过）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'issue_url');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `issue_url` VARCHAR(512) DEFAULT NULL COMMENT ''问题记录地址（禅道 Base URL）'' AFTER `enabled`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'issue_account');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `issue_account` VARCHAR(128) DEFAULT NULL COMMENT ''问题记录系统账号'' AFTER `issue_url`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'issue_password');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `issue_password` VARCHAR(512) DEFAULT NULL COMMENT ''问题记录系统密码（AES 加密）'' AFTER `issue_account`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'config_json');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `config_json` TEXT DEFAULT NULL COMMENT ''项目扩展配置 JSON'' AFTER `issue_password`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 项目成员表
CREATE TABLE IF NOT EXISTS `project_member` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id`  BIGINT       NOT NULL                COMMENT '项目 ID',
  `user_id`     BIGINT       NOT NULL                COMMENT '用户 ID',
  `role`        VARCHAR(16)  NOT NULL DEFAULT 'MEMBER' COMMENT 'OWNER 负责人 / MEMBER 普通成员',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_project_user` (`project_id`, `user_id`),
  KEY `idx_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目成员';

-- 3. 项目负责人角色（ID 3）及其菜单授权：项目入口 / 缺陷 / 需求 / 任务 / 系统配置 / 个性化 / 消息
INSERT IGNORE INTO `sys_role` (`id`,`name`,`code`,`description`,`enabled`) VALUES
  (3,'项目负责人','manager','可新增项目、维护项目配置与项目成员',1);

INSERT IGNORE INTO `sys_role_menu` (`role_id`,`menu_id`) VALUES
  (3,1),(3,2),(3,3),(3,4),(3,10),(3,11),(3,12),(3,13),(3,15);

-- 4. 示例负责人账号 leader / admin123（不覆盖已存在的同 ID 账号）
INSERT IGNORE INTO `sys_user` (`id`,`username`,`password`,`nickname`,`role`,`dept_id`,`enabled`,`created_at`,`updated_at`) VALUES
  (4,'leader','$2a$10$QW4szZcJ7oUFQP8OqbMr1.NNFMymMvh/qXcERCfMHuhmVK.nI7R/m','项目负责人','manager',2,1,NOW(),NOW());
INSERT IGNORE INTO `sys_user_role` (`user_id`,`role_id`) VALUES (4,3);

-- 5. 示例成员关系：leader 负责订单服务，并参与支付服务
INSERT IGNORE INTO `project_member` (`project_id`,`user_id`,`role`) VALUES
  (1,4,'OWNER'), (2,4,'MEMBER');

ALTER TABLE `sys_role` AUTO_INCREMENT=4;
ALTER TABLE `sys_user` AUTO_INCREMENT=5;
ALTER TABLE `project_member` AUTO_INCREMENT=3;

-- 完成。核对：
--   SHOW COLUMNS FROM project_module LIKE 'issue%';
--   SELECT * FROM project_member;
--   SELECT id,name,code FROM sys_role WHERE code='manager';
--   SELECT id,username,role FROM sys_user WHERE username='leader';
