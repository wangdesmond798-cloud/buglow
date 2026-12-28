-- 多人各自本机运行后端、共享同一服务器数据库的隔离补丁
-- 1) 任务/批次/派单按发起人账号隔离，避免两个本地后端互相覆盖进行中状态
-- 2) 本地工作副本路径由各人本机后端的 BUGFLOW_LOCAL_PATH 决定，不写入共享库

ALTER TABLE fix_task ADD COLUMN user_id BIGINT DEFAULT NULL COMMENT '发起人账号ID（本机执行归属）' AFTER id;
ALTER TABLE fix_batch ADD COLUMN user_id BIGINT DEFAULT NULL COMMENT '发起人账号ID（本机执行归属）' AFTER id;
ALTER TABLE codex_dispatch_plan ADD COLUMN user_id BIGINT DEFAULT NULL COMMENT '发起人账号ID（本机执行归属）' AFTER id;

ALTER TABLE fix_task ADD INDEX idx_fix_task_user_status (user_id, status);
ALTER TABLE fix_batch ADD INDEX idx_fix_batch_user_created (user_id, created_at);
ALTER TABLE codex_dispatch_plan ADD INDEX idx_codex_plan_user_created (user_id, created_at);

-- 清理上一版基于共享库心跳/代理队列的个人路径记录（执行改由本机后端配置决定）
DELETE FROM user_workspace;
DELETE FROM agent_command;
