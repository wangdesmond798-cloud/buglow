-- =============================================================
-- BugFlow 增量升级脚本：项目归属团队 + 项目入口页
-- 适用：已按 schema.sql / patch_sys_user.sql 建好库的场景
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_project_team.sql
-- 说明：全部使用幂等写法，可重复执行
-- =============================================================

-- 1. project_module 增加 dept_id 列（已存在则跳过）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'project_module' AND COLUMN_NAME = 'dept_id');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `project_module` ADD COLUMN `dept_id` BIGINT DEFAULT NULL COMMENT ''所属团队/部门 ID'' AFTER `description`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 给示例项目分配团队：订单/支付→研发中心(2)，用户中心→运营中心(3)
UPDATE `project_module` SET `dept_id` = 2 WHERE `code` IN ('ORDER','PAY') AND (`dept_id` IS NULL OR `dept_id` = 0);
UPDATE `project_module` SET `dept_id` = 3 WHERE `code` = 'USER' AND (`dept_id` IS NULL OR `dept_id` = 0);

-- 3. 菜单“缺陷清单”改为“我的项目”入口页（按 id 更新，重复执行无副作用）
UPDATE `sys_menu` SET `name` = '我的项目', `code` = 'bug:project:list', `path` = '/projects', `icon` = 'Grid'
  WHERE `id` = 2;

-- 4. 示例用户：密码均为 admin123（BCrypt），不覆盖已存在的账号
INSERT IGNORE INTO `sys_user` (`id`,`username`,`password`,`nickname`,`role`,`dept_id`,`enabled`,`created_at`,`updated_at`) VALUES
  (1,'admin','$2a$10$QW4szZcJ7oUFQP8OqbMr1.NNFMymMvh/qXcERCfMHuhmVK.nI7R/m','管理员','admin',NULL,1,NOW(),NOW()),
  (2,'dev','$2a$10$QW4szZcJ7oUFQP8OqbMr1.NNFMymMvh/qXcERCfMHuhmVK.nI7R/m','研发成员','user',2,1,NOW(),NOW()),
  (3,'ops','$2a$10$QW4szZcJ7oUFQP8OqbMr1.NNFMymMvh/qXcERCfMHuhmVK.nI7R/m','运营成员','user',3,1,NOW(),NOW());

INSERT IGNORE INTO `sys_user_role` (`user_id`,`role_id`) VALUES (1,1),(2,2),(3,2);
INSERT IGNORE INTO `sys_role_menu` (`role_id`,`menu_id`) VALUES
  (2,1),(2,2),(2,3),(2,4),(2,11),(2,12);

ALTER TABLE `sys_user` AUTO_INCREMENT=4;

-- 完成。核对：
--   SELECT id,name,dept_id FROM project_module;
--   SELECT id,username,role,dept_id FROM sys_user;
--   SELECT id,name,path FROM sys_menu WHERE id=2;
