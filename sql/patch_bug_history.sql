-- 禅道缺陷操作历史/评论本地缓存：REST API v1 不返回 actions，通过 session JSON 接口补拉
CREATE TABLE IF NOT EXISTS `bug_history` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `source_bug_id` bigint NOT NULL COMMENT '禅道缺陷 ID',
  `action_id` bigint NOT NULL COMMENT '禅道操作记录 ID',
  `actor` varchar(128) DEFAULT NULL COMMENT '操作人',
  `action` varchar(64) DEFAULT NULL COMMENT '禅道操作代码：opened/assigned/resolved/closed/commented 等',
  `action_name` varchar(128) DEFAULT NULL COMMENT '操作中文名称',
  `action_date` datetime DEFAULT NULL COMMENT '禅道操作时间',
  `comment` text COMMENT '备注/评论（富文本 HTML）',
  `desc_html` text COMMENT '禅道生成的中文历史描述（含加粗等 HTML）',
  `history_json` text COMMENT '字段变更明细 JSON',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '本地缓存时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bug_action` (`source_bug_id`, `action_id`),
  KEY `idx_source_bug` (`source_bug_id`, `action_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='禅道缺陷历史记录（操作日志与评论）';
