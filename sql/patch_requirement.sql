-- =============================================================
-- BugFlow 增量升级脚本：项目需求 + 缺陷状态统计口径
-- 适用：已按 schema.sql / patch_notify_job.sql 建好的库
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_requirement.sql
-- 说明：全部使用 IF NOT EXISTS / NOT EXISTS 写法，可重复执行
-- =============================================================
USE `bugflow`;

-- 1. 需求表：禅道 story 同步或手工维护，幂等键 (source_system, source_story_id)
CREATE TABLE IF NOT EXISTS `requirement` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `module_id`       BIGINT       NOT NULL                COMMENT '所属项目模块 ID',
  `source_system`   VARCHAR(32)  NOT NULL DEFAULT 'zentao' COMMENT '来源系统：zentao / manual',
  `source_story_id` BIGINT           DEFAULT NULL        COMMENT '禅道需求 ID，手工录入为空',
  `title`           VARCHAR(512) NOT NULL                COMMENT '需求标题',
  `description`     TEXT             DEFAULT NULL        COMMENT '需求描述',
  `source_status`   VARCHAR(64)      DEFAULT NULL        COMMENT '禅道原始状态',
  `status`          VARCHAR(32)  NOT NULL DEFAULT 'DRAFT' COMMENT '本地状态：DRAFT/REVIEWING/DEVELOPING/TESTING/DONE',
  `priority`        VARCHAR(32)      DEFAULT NULL        COMMENT '优先级：高/中/低',
  `assignee`        VARCHAR(64)      DEFAULT NULL        COMMENT '负责人',
  `changed_date`    DATETIME         DEFAULT NULL        COMMENT '最后变更时间',
  `zentao_url`      VARCHAR(512)     DEFAULT NULL        COMMENT '禅道需求原链接',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_story_source` (`source_system`, `source_story_id`),
  KEY `idx_requirement_module` (`module_id`),
  KEY `idx_requirement_status` (`status`),
  KEY `idx_requirement_changed` (`changed_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目需求（禅道 story 同步/手工维护）';

-- 2. 菜单：缺陷管理下新增「需求清单」
INSERT INTO `sys_menu`
  (`parent_id`,`name`,`code`,`type`,`path`,`icon`,`sort`,`visible`,`enabled`)
SELECT 1, '需求清单', 'bug:requirement:list', 'M', '/requirements', 'Document', 2, 1, 1
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `code` = 'bug:requirement:list');

-- 3. 角色授权：管理员与普通用户均可查看需求
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.id, m.id
FROM `sys_role` r
JOIN `sys_menu` m ON m.code = 'bug:requirement:list'
WHERE r.code IN ('admin', 'user');

-- 4. 示例需求（固定 ID，重复执行不会重复插入）
INSERT IGNORE INTO `requirement`
  (`id`,`module_id`,`source_system`,`source_story_id`,`title`,`description`,`source_status`,`status`,`priority`,`assignee`,`changed_date`,`zentao_url`) VALUES
  (301,1,'zentao',2201,'支持购物车批量下单','一次提交多个商品，复用同一收货地址','active','DEVELOPING','高','张三','2026-12-18 10:00:00','zentao://story/2201'),
  (302,1,'zentao',2202,'订单导出增加时间范围筛选','按创建时间导出订单明细','reviewed','REVIEWING','中','张三','2026-12-17 15:30:00','zentao://story/2202'),
  (303,2,'zentao',2301,'接入新的支付渠道对账文件','支持渠道对账文件自动下载与解析','draft','DRAFT','中','李四','2026-12-16 09:00:00','zentao://story/2301'),
  (304,3,'zentao',2401,'用户资料支持多邮箱绑定','绑定后可用于登录与找回密码','closed','DONE','低','王五','2026-12-15 18:00:00','zentao://story/2401');

ALTER TABLE `requirement` AUTO_INCREMENT=305;

-- 5. 缺陷状态补充说明（应用口径，不改表结构）
-- 已完成 = FIXED；待确认 = REVIEWING；已解决 = RESOLVED；未解决 = PENDING/ASSIGNED/FIXING/FAILED/IGNORED
-- UNRESOLVED 作为列表筛选的虚拟状态，表示上述“未解决”集合。

-- 完成。核对：
--   SHOW TABLES LIKE 'requirement';
--   SELECT id,name,path FROM sys_menu WHERE code = 'bug:requirement:list';
--   SELECT id,module_id,status FROM requirement;
