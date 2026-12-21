-- =============================================================
-- BugFlow 增量升级脚本：从「仅业务表」旧库升级到「业务 + 系统管理」结构
-- 适用：之前已用旧版 schema.sql 建过库、不想删库重建的场景
-- 全新安装请直接用 schema.sql，本脚本可忽略
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p < sql/patch_sys_user.sql
-- 说明：全部使用 IF NOT EXISTS / 条件判断，可重复执行
-- =============================================================
USE `bugflow`;

-- 0. 先确保 sys_user 表存在（旧版 6 表库可能根本没有此表）
CREATE TABLE IF NOT EXISTS `sys_user` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username`      VARCHAR(64)  NOT NULL                COMMENT '登录账号',
  `password`      VARCHAR(128) NOT NULL                COMMENT '密码（BCrypt）',
  `nickname`      VARCHAR(64)      DEFAULT NULL        COMMENT '显示名称',
  `role`          VARCHAR(32)  NOT NULL DEFAULT 'user' COMMENT '角色：admin/user',
  `theme`         TEXT             DEFAULT NULL        COMMENT '界面设计配置（JSON）',
  `enabled`       TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用：1启用 0停用',
  `last_login_at` DATETIME         DEFAULT NULL        COMMENT '最近登录时间',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  KEY `idx_enabled` (`enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户';

-- 1. sys_user 补齐系统管理字段（已存在则跳过，避免重复加列报错）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA='bugflow' AND TABLE_NAME='sys_user' AND COLUMN_NAME='dept_id');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `sys_user` ADD COLUMN `dept_id` BIGINT DEFAULT NULL COMMENT ''所属部门 ID'' AFTER `role`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA='bugflow' AND TABLE_NAME='sys_user' AND COLUMN_NAME='phone');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `sys_user` ADD COLUMN `phone` VARCHAR(32) DEFAULT NULL COMMENT ''手机号'' AFTER `dept_id`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA='bugflow' AND TABLE_NAME='sys_user' AND COLUMN_NAME='email');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `sys_user` ADD COLUMN `email` VARCHAR(128) DEFAULT NULL COMMENT ''邮箱'' AFTER `phone`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA='bugflow' AND TABLE_NAME='sys_user' AND COLUMN_NAME='theme');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE `sys_user` ADD COLUMN `theme` TEXT DEFAULT NULL COMMENT ''界面设计配置（JSON）'' AFTER `email`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 新增系统管理表
CREATE TABLE IF NOT EXISTS `sys_dept` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `parent_id`   BIGINT       NOT NULL DEFAULT 0      COMMENT '父部门 ID，0 为顶级',
  `name`        VARCHAR(64)  NOT NULL                COMMENT '部门名称',
  `code`        VARCHAR(64)      DEFAULT NULL        COMMENT '部门编码',
  `leader`      VARCHAR(64)      DEFAULT NULL        COMMENT '负责人',
  `sort`        INT              DEFAULT 0           COMMENT '排序',
  `enabled`     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='部门';

CREATE TABLE IF NOT EXISTS `sys_role` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`        VARCHAR(64)  NOT NULL                COMMENT '角色名称',
  `code`        VARCHAR(64)  NOT NULL                COMMENT '角色编码（唯一）',
  `description` VARCHAR(256)     DEFAULT NULL        COMMENT '说明',
  `enabled`     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色';

CREATE TABLE IF NOT EXISTS `sys_menu` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `parent_id`   BIGINT       NOT NULL DEFAULT 0      COMMENT '父菜单 ID，0 为顶级',
  `name`        VARCHAR(64)  NOT NULL                COMMENT '菜单名称',
  `code`        VARCHAR(128)     DEFAULT NULL        COMMENT '权限标识',
  `type`        VARCHAR(8)   NOT NULL DEFAULT 'M'    COMMENT '类型：D目录 M菜单 B按钮',
  `path`        VARCHAR(256)     DEFAULT NULL        COMMENT '路由路径',
  `component`   VARCHAR(256)     DEFAULT NULL        COMMENT '前端组件路径',
  `icon`        VARCHAR(64)      DEFAULT NULL        COMMENT '图标名',
  `sort`        INT              DEFAULT 0           COMMENT '排序',
  `visible`     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否可见',
  `enabled`     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜单';

CREATE TABLE IF NOT EXISTS `sys_user_role` (
  `user_id`     BIGINT       NOT NULL                COMMENT '用户 ID',
  `role_id`     BIGINT       NOT NULL                COMMENT '角色 ID',
  PRIMARY KEY (`user_id`, `role_id`),
  KEY `idx_role` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户角色关联';

CREATE TABLE IF NOT EXISTS `sys_role_menu` (
  `role_id`     BIGINT       NOT NULL                COMMENT '角色 ID',
  `menu_id`     BIGINT       NOT NULL                COMMENT '菜单 ID',
  PRIMARY KEY (`role_id`, `menu_id`),
  KEY `idx_menu` (`menu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色菜单关联';

-- 3. 初始数据（幂等）
INSERT IGNORE INTO `sys_role` (`id`,`name`,`code`,`description`,`enabled`) VALUES
  (1,'管理员','admin','系统管理员，拥有全部权限',1),
  (2,'普通用户','user','普通用户，按授权访问菜单',1);

INSERT IGNORE INTO `sys_dept` (`id`,`parent_id`,`name`,`code`,`leader`,`sort`,`enabled`) VALUES
  (1,0,'总公司','ROOT','',0,1),
  (2,1,'研发中心','RD','张三',1,1),
  (3,1,'运营中心','OP','李四',2,1);

INSERT IGNORE INTO `sys_menu` (`id`,`parent_id`,`name`,`code`,`type`,`path`,`icon`,`sort`,`visible`,`enabled`) VALUES
  (1,0,'缺陷管理','','D','/bugs','List',1,1,1),
  (2,1,'我的项目','bug:project:list','M','/projects','Grid',1,1,1),
  (3,0,'任务中心','','D','/tasks','Setting',2,1,1),
  (4,3,'任务列表','task:list','M','/tasks','Tickets',1,1,1),
  (5,0,'系统管理','','D','/system','UserFilled',3,1,1),
  (6,5,'用户管理','system:user:list','M','/system/user','User',1,1,1),
  (7,5,'角色管理','system:role:list','M','/system/role','Avatar',2,1,1),
  (8,5,'菜单管理','system:menu:list','M','/system/menu','Menu',3,1,1),
  (9,5,'部门管理','system:dept:list','M','/system/dept','OfficeBuilding',4,1,1),
  (10,0,'系统配置','system:settings:list','M','/settings','Tools',4,1,1),
  (11,5,'界面设计','system:theme:list','M','/system/theme','Brush',5,1,1),
  (12,5,'列表设计','system:list-design:list','M','/system/list-design','Grid',6,1,1);

INSERT IGNORE INTO `sys_user_role` (`user_id`,`role_id`) VALUES (1,1);
INSERT IGNORE INTO `sys_role_menu` (`role_id`,`menu_id`) VALUES
  (1,1),(1,2),(1,3),(1,4),(1,5),(1,6),(1,7),(1,8),(1,9),(1,10),(1,11),(1,12),
  (2,1),(2,2),(2,3),(2,4),(2,11),(2,12);

-- 完成。核对：SHOW TABLES; 应含 sys_role/sys_menu/sys_dept/sys_user_role/sys_role_menu
