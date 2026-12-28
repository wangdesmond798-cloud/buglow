-- =============================================================
-- BugFlow 增量升级脚本：批量修复
-- 适用：已按 schema.sql 建立库的场景
-- 执行：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -P 3306 -u root -p bugflow < sql/patch_batch_fix.sql
-- 说明：全幂等，可重复执行。
--   1) fix_batch      批量修复批次
--   2) fix_batch_item 批次中的单个缺陷项
-- 无需重启前端；后端新增接口需重启 8080 服务。
-- =============================================================

USE `bugflow`;

-- 1. 批次表
CREATE TABLE IF NOT EXISTS `fix_batch` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`            VARCHAR(128) NOT NULL                COMMENT '批次名称',
  `status`          VARCHAR(20)  NOT NULL DEFAULT 'RUNNING' COMMENT 'RUNNING/COMPLETED/CANCELLED',
  `total`           INT          NOT NULL DEFAULT 0       COMMENT '缺陷总数',
  `processed`       INT          NOT NULL DEFAULT 0       COMMENT '已处理数',
  `succeeded`       INT          NOT NULL DEFAULT 0       COMMENT '成功数',
  `failed`          INT          NOT NULL DEFAULT 0       COMMENT '失败数',
  `skipped`         INT          NOT NULL DEFAULT 0       COMMENT '跳过数（含取消）',
  `current_bug_id`  BIGINT       DEFAULT NULL            COMMENT '当前正在处理的缺陷 ID',
  `current_bug_title` VARCHAR(512) DEFAULT NULL          COMMENT '当前正在处理的缺陷标题',
  `acceptance`      TEXT                                 COMMENT '统一验收标准',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `finished_at`     DATETIME     DEFAULT NULL            COMMENT '结束时间',
  PRIMARY KEY (`id`),
  KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='批量修复批次';

-- 2. 批次项表
CREATE TABLE IF NOT EXISTS `fix_batch_item` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `batch_id`        BIGINT       NOT NULL                COMMENT '批次 ID',
  `bug_id`          BIGINT       NOT NULL                COMMENT '缺陷 ID',
  `bug_title`       VARCHAR(512) DEFAULT NULL            COMMENT '缺陷标题快照',
  `status`          VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/SUCCESS/FAILED/SKIPPED/CANCELLED',
  `task_id`         BIGINT       DEFAULT NULL            COMMENT '关联修复任务 ID',
  `chat_id`         VARCHAR(64)  DEFAULT NULL            COMMENT 'Cursor 会话 ID',
  `message`         TEXT                                 COMMENT '结果/跳过/失败说明',
  `changed_files`   TEXT                                 COMMENT '变更文件列表',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `started_at`      DATETIME     DEFAULT NULL            COMMENT '开始时间',
  `finished_at`     DATETIME     DEFAULT NULL            COMMENT '结束时间',
  PRIMARY KEY (`id`),
  KEY `idx_batch_id` (`batch_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='批量修复批次项';

-- 3. 校验
SHOW TABLES LIKE 'fix_batch%';
