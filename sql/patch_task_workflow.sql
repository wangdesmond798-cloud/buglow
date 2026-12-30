-- BugFlow 增量升级脚本：任务留言、验收勾选、执行步骤、批量修复策略
-- 后端启动时会自动创建以下新表（TaskExtraStore），本脚本仅供自动建表失败时手动执行。
-- 只新增表，不修改已有表；可重复执行。

CREATE TABLE IF NOT EXISTS `fix_task_comment` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_id`     BIGINT       NOT NULL                COMMENT '关联修复任务 ID',
  `kind`        VARCHAR(16)  NOT NULL                COMMENT 'COMMENT/APPROVE/FORCE_APPROVE/REJECT/REWORK/SYSTEM',
  `user_id`     BIGINT       DEFAULT NULL            COMMENT '作者账号 ID',
  `author`      VARCHAR(64)  DEFAULT NULL            COMMENT '作者名称',
  `content`     TEXT                                 COMMENT '内容',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_task_id` (`task_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='修复任务留言与复核意见';

CREATE TABLE IF NOT EXISTS `fix_task_extra` (
  `task_id`     BIGINT       NOT NULL                COMMENT '关联修复任务 ID',
  `checks`      TEXT                                 COMMENT '已勾选的验收项（JSON 数组）',
  `progress`    MEDIUMTEXT                           COMMENT 'AI 执行步骤（JSON 数组）',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='修复任务扩展信息';

CREATE TABLE IF NOT EXISTS `fix_batch_extra` (
  `batch_id`    BIGINT       NOT NULL                COMMENT '关联批次 ID',
  `fail_policy` VARCHAR(16)  NOT NULL DEFAULT 'CONTINUE' COMMENT 'CONTINUE=失败后继续 / STOP=失败即停',
  `sort_policy` VARCHAR(16)  NOT NULL DEFAULT 'PRIORITY' COMMENT 'PRIORITY=优先级优先 / SELECTED=勾选顺序',
  PRIMARY KEY (`batch_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='批量修复扩展设置';
