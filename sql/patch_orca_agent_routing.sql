-- ============================================================
-- Orca 统筹模式：所有缺陷统一走 Orca，由 Codex 无头决策者按缺陷特征动态路由 Agent
-- 幂等执行；只调整 ai_provider.orca 的路由配置与各项目默认 AI
-- ============================================================

UPDATE `ai_provider`
SET `enabled` = 1,
    `config_json` = JSON_SET(
        JSON_SET(
            JSON_SET(COALESCE(`config_json`, '{}'), '$.agent', 'auto'),
            '$.agentPool', JSON_ARRAY('cursor', 'codex')
        ),
        '$.coordinatorAgent', 'codex'
    )
WHERE `code` = 'orca';

-- 所有项目模块默认 AI 统一切到 orca（Orca 统筹执行，Agent 按候选池动态选定）
UPDATE `project_module`
SET `default_provider` = 'orca'
WHERE `default_provider` IS NULL OR `default_provider` <> 'orca';

SELECT `code`, `enabled`, `config_json` FROM `ai_provider` WHERE `code` = 'orca';
SELECT `id`, `name`, `default_provider` FROM `project_module`;
