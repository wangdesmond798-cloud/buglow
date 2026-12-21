-- ============================================================
-- 补丁：fix_result.test_summary 扩容为 TEXT
-- 原因：AI 一键修复返回的修复说明（Cursor result 字段）可能超过 1024 字符，
--       原 VARCHAR(1024) 会触发 Data too long，导致「代码已改却被判失败」。
-- 幂等：可重复执行。
-- ============================================================

ALTER TABLE `fix_result`
  MODIFY COLUMN `test_summary` TEXT DEFAULT NULL COMMENT '测试结论摘要（AI 修复说明可能较长）';

-- 校验
SHOW COLUMNS FROM `fix_result` LIKE 'test_summary';
