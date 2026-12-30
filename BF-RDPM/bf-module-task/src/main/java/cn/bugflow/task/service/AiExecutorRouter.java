package cn.bugflow.task.service;

import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.entity.FixTask;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * AI 执行器路由：按项目默认 Provider（project_module.default_provider）与任务记录（fix_task.ai_provider）
 * 选择 CursorCliExecutor 或 OrcaCliExecutor。历史任务无 ai_provider 时按 Cursor 处理，
 * 但若 chatId 带有 "orca:" 前缀则自动识别为 Orca 会话，保证平滑升级。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiExecutorRouter {

    private final CursorCliExecutor cursor;
    private final OrcaCliExecutor orca;
    private final ProjectModuleMapper moduleMapper;

    /** 项目默认 Provider 编码；未配置时回退全局默认 cursor */
    public String defaultCode(Long moduleId) {
        if (moduleId == null) return "cursor";
        try {
            ProjectModule module = moduleMapper.selectById(moduleId);
            String code = module == null ? null : module.getDefaultProvider();
            return StringUtils.hasText(code) ? code.trim().toLowerCase(Locale.ROOT) : "cursor";
        } catch (Exception e) {
            log.debug("读取项目默认 Provider 失败 moduleId={} reason={}", moduleId, e.getMessage());
            return "cursor";
        }
    }

    public AiExecutor forModule(Long moduleId) {
        return resolve(defaultCode(moduleId));
    }

    public AiExecutor forTask(FixTask task) {
        if (task == null) return cursor;
        String code = task.getAiProvider();
        if (!StringUtils.hasText(code)) {
            return OrcaCliExecutor.parseSession(task.getChatId()) != null ? orca : cursor;
        }
        return resolve(code.trim().toLowerCase(Locale.ROOT));
    }

    public AiExecutor resolve(String code) {
        if (!StringUtils.hasText(code) || "cursor".equalsIgnoreCase(code)) {
            return cursor;
        }
        if ("orca".equalsIgnoreCase(code)) {
            return orca;
        }
        throw new BizException(400, "不支持的 AI Provider：" + code + "（当前支持 cursor / orca）");
    }

    /** 是否存在任一已启用的修复执行器（供批量修复 / Codex 派单前置校验） */
    public boolean anyEnabled() {
        return cursor.isEnabled() || orca.isEnabled();
    }
}
