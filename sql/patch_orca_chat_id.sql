-- ============================================================
-- Orca 会话句柄持久化：扩容 fix_task.chat_id
-- Orca 句柄形如 orca:<worktreeSelector>|<terminalHandle>|<agent>，
-- 长度通常 150~250 字符，原 varchar(64) 无法容纳，会导致自动续轮
-- 重试与对话追问找不到会话句柄。幂等执行。
-- ============================================================

ALTER TABLE `fix_task`
  MODIFY COLUMN `chat_id` varchar(512) DEFAULT NULL COMMENT 'AI 会话句柄（Cursor UUID 或 Orca 多段句柄）';
