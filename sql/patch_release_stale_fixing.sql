-- ============================================================
-- 修复「取消/中断后仍显示进行中」的存量数据（幂等）
-- 1) 超时的 CREATED/ASSIGNED/FIXING 任务退回 PENDING，并同步缺陷状态
-- 2) 已 CANCELLED/COMPLETED 批次中残留的 RUNNING 明细收尾为 CANCELLED
-- 3) 超过 30 分钟仍 RUNNING 的僵尸批次收尾，未结束明细标 CANCELLED 并重算计数
-- ============================================================

-- 1) 释放超时仍占用本地工作副本的修复任务（当前正在执行且未超时的任务不受影响）
UPDATE `fix_task`
SET `status` = 'PENDING'
WHERE `status` IN ('CREATED', 'ASSIGNED', 'FIXING')
  AND `timeout_at` IS NOT NULL
  AND `timeout_at` < NOW();

UPDATE `bug` b
SET b.`fix_status` = 'PENDING'
WHERE b.`fix_status` = 'FIXING'
  AND NOT EXISTS (
    SELECT 1 FROM `fix_task` t
    WHERE t.`bug_id` = b.`id` AND t.`status` IN ('CREATED', 'ASSIGNED', 'FIXING')
  );

-- 2) 已结束批次下残留的 RUNNING 明细
UPDATE `fix_batch_item` i
JOIN `fix_batch` ba ON ba.`id` = i.`batch_id`
SET i.`status` = 'CANCELLED',
    i.`message` = '批次已取消',
    i.`finished_at` = COALESCE(i.`finished_at`, NOW())
WHERE i.`status` = 'RUNNING'
  AND ba.`status` IN ('CANCELLED', 'COMPLETED');

-- 3) 超过 30 分钟仍 RUNNING 的僵尸批次（后台线程已不存在）
UPDATE `fix_batch_item` i
JOIN `fix_batch` ba ON ba.`id` = i.`batch_id`
SET i.`status` = 'CANCELLED',
    i.`message` = '批次已取消',
    i.`finished_at` = COALESCE(i.`finished_at`, NOW())
WHERE ba.`status` = 'RUNNING'
  AND ba.`created_at` < DATE_SUB(NOW(), INTERVAL 30 MINUTE)
  AND i.`status` IN ('PENDING', 'RUNNING');

UPDATE `fix_batch` ba
SET ba.`status` = 'COMPLETED',
    ba.`current_bug_id` = NULL,
    ba.`current_bug_title` = NULL,
    ba.`finished_at` = COALESCE(ba.`finished_at`, NOW()),
    ba.`processed` = (SELECT COUNT(*) FROM `fix_batch_item` i
                      WHERE i.`batch_id` = ba.`id` AND i.`status` NOT IN ('PENDING', 'RUNNING')),
    ba.`succeeded` = (SELECT COUNT(*) FROM `fix_batch_item` i
                      WHERE i.`batch_id` = ba.`id` AND i.`status` = 'SUCCESS'),
    ba.`failed` = (SELECT COUNT(*) FROM `fix_batch_item` i
                   WHERE i.`batch_id` = ba.`id` AND i.`status` = 'FAILED'),
    ba.`skipped` = (SELECT COUNT(*) FROM `fix_batch_item` i
                    WHERE i.`batch_id` = ba.`id` AND i.`status` IN ('SKIPPED', 'CANCELLED'))
WHERE ba.`status` = 'RUNNING'
  AND ba.`created_at` < DATE_SUB(NOW(), INTERVAL 30 MINUTE)
  AND NOT EXISTS (
    SELECT 1 FROM `fix_batch_item` i
    WHERE i.`batch_id` = ba.`id` AND i.`status` IN ('PENDING', 'RUNNING')
  );

-- 重算已取消/已完成批次的计数
UPDATE `fix_batch` ba
SET ba.`processed` = (SELECT COUNT(*) FROM `fix_batch_item` i
                      WHERE i.`batch_id` = ba.`id` AND i.`status` NOT IN ('PENDING', 'RUNNING')),
    ba.`succeeded` = (SELECT COUNT(*) FROM `fix_batch_item` i
                      WHERE i.`batch_id` = ba.`id` AND i.`status` = 'SUCCESS'),
    ba.`failed` = (SELECT COUNT(*) FROM `fix_batch_item` i
                   WHERE i.`batch_id` = ba.`id` AND i.`status` = 'FAILED'),
    ba.`skipped` = (SELECT COUNT(*) FROM `fix_batch_item` i
                    WHERE i.`batch_id` = ba.`id` AND i.`status` IN ('SKIPPED', 'CANCELLED'))
WHERE ba.`status` IN ('CANCELLED', 'COMPLETED');

-- 非运行中的批次不再保留「当前缺陷」展示
UPDATE `fix_batch`
SET `current_bug_id` = NULL, `current_bug_title` = NULL
WHERE `status` <> 'RUNNING'
  AND (`current_bug_id` IS NOT NULL OR `current_bug_title` IS NOT NULL);
