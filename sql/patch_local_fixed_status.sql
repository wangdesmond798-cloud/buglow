-- 本地修复状态统一：REVIEWING（本地已改完待测试/复核）-> LOCAL_FIXED（本地已修复）
-- 仅更新本地库状态，不回写禅道；同时新增「本地 AI 已解决」AI_RESOLVED 的索引，状态列均为 varchar(32) 无需扩容。

UPDATE bug SET fix_status = 'LOCAL_FIXED', updated_at = NOW() WHERE fix_status = 'REVIEWING';
UPDATE fix_task SET status = 'LOCAL_FIXED' WHERE status = 'REVIEWING';

SELECT 'bug' AS tbl, fix_status AS status, COUNT(*) AS cnt FROM bug GROUP BY fix_status
UNION ALL
SELECT 'fix_task' AS tbl, status AS status, COUNT(*) AS cnt FROM fix_task GROUP BY status;
