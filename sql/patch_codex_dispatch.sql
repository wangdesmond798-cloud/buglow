-- =============================================================
-- BugFlow 增量升级脚本：Codex 按模块分批派单
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_codex_dispatch.sql
-- 说明：全幂等，可重复执行。
--   1) codex_dispatch_plan  派单计划主表（手动 / 定时触发）
--   2) codex_dispatch_item  按模块分批后的缺陷分配明细
-- =============================================================

USE `bugflow`;

CREATE TABLE IF NOT EXISTS `codex_dispatch_plan` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`          VARCHAR(128) NOT NULL                COMMENT '计划名称',
  `trigger_type`  VARCHAR(16)  NOT NULL DEFAULT 'MANUAL' COMMENT '触发方式：MANUAL / SCHEDULED',
  `status`        VARCHAR(16)  NOT NULL DEFAULT 'RUNNING' COMMENT '状态：RUNNING / COMPLETED / CANCELLED',
  `summary`       TEXT                                 COMMENT 'Codex 分配说明',
  `batch_count`   INT          NOT NULL DEFAULT 0       COMMENT '批次数',
  `total`         INT          NOT NULL DEFAULT 0       COMMENT '缺陷总数',
  `processed`     INT          NOT NULL DEFAULT 0       COMMENT '已处理数',
  `succeeded`     INT          NOT NULL DEFAULT 0       COMMENT '成功数',
  `failed`        INT          NOT NULL DEFAULT 0       COMMENT '失败数',
  `skipped`       INT          NOT NULL DEFAULT 0       COMMENT '跳过/取消数',
  `auto_execute`  TINYINT(1)   NOT NULL DEFAULT 1       COMMENT '是否分配后立即执行',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `finished_at`   DATETIME     DEFAULT NULL            COMMENT '完成时间',
  PRIMARY KEY (`id`),
  KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Codex 按模块分批派单计划';

CREATE TABLE IF NOT EXISTS `codex_dispatch_item` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `plan_id`       BIGINT       NOT NULL                COMMENT '关联计划 ID',
  `batch_no`      INT          NOT NULL DEFAULT 1       COMMENT '批次序号',
  `module_id`     BIGINT       DEFAULT NULL            COMMENT '项目模块 ID',
  `module_name`   VARCHAR(128) DEFAULT NULL            COMMENT '项目模块名称',
  `bug_id`        BIGINT       NOT NULL                COMMENT '缺陷 ID',
  `bug_title`     VARCHAR(512) DEFAULT NULL            COMMENT '缺陷标题',
  `reason`        VARCHAR(512) DEFAULT NULL            COMMENT 'Codex 本批分配理由',
  `status`        VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING / RUNNING / SUCCESS / FAILED / SKIPPED / CANCELLED',
  `task_id`       BIGINT       DEFAULT NULL            COMMENT '生成的修复任务 ID',
  `chat_id`       VARCHAR(64)  DEFAULT NULL            COMMENT 'Cursor 会话 ID',
  `message`       TEXT                                 COMMENT '执行结果说明',
  `changed_files` TEXT                                 COMMENT '变更文件列表',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `finished_at`   DATETIME     DEFAULT NULL            COMMENT '完成时间',
  PRIMARY KEY (`id`),
  KEY `idx_plan_batch` (`plan_id`, `batch_no`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Codex 按模块分批派单明细';

SHOW TABLES LIKE 'codex_dispatch_%';
