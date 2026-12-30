package cn.bugflow.system.job;

import cn.bugflow.task.dto.CodexDispatchRequest;
import cn.bugflow.task.dto.CodexDispatchResult;
import cn.bugflow.task.service.CodexDispatchService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 定时任务：Orca 统筹分批派单（Codex 决策者分批，Orca 建隔离工作树并选定执行 Agent）。
 * 在「系统管理 → 定时任务」中新建任务，选择 handlerName = codexDispatchJob 并配置 CRON 即可自动派单。
 * 处理器参数可留空，或填 JSON（如 {"acceptance":"修复后补充单元测试","titleKeywords":"学协会管理,成果库","titleLevel":2}），也可直接填纯文本验收标准。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CodexDispatchJobHandler implements JobHandler {

    private final CodexDispatchService codexDispatchService;
    private final ObjectMapper objectMapper;

    @Override
    public String name() {
        return "codexDispatchJob";
    }

    @Override
    public String execute(String param) {
        CodexDispatchRequest req = new CodexDispatchRequest();
        req.setTriggerType("SCHEDULED");
        req.setAutoExecute(true);
        if (StringUtils.hasText(param)) {
            String trimmed = param.trim();
            if (trimmed.startsWith("{")) {
                try {
                    req = objectMapper.readValue(trimmed, CodexDispatchRequest.class);
                    req.setTriggerType("SCHEDULED");
                    req.setAutoExecute(true);
                } catch (Exception e) {
                    log.warn("Codex 派单定时任务参数解析失败，按纯文本验收标准处理：{}", e.getMessage());
                    req = new CodexDispatchRequest();
                    req.setAcceptance(trimmed);
                }
            } else {
                req = new CodexDispatchRequest();
                req.setAcceptance(trimmed);
            }
        }
        // 多人各自本机运行后端时，用环境变量区分定时任务归属账号，避免两边共享库任务串扰
        if (req.getUserId() == null && StringUtils.hasText(System.getenv("BUGFLOW_JOB_USER_ID"))) {
            try {
                req.setUserId(Long.valueOf(System.getenv("BUGFLOW_JOB_USER_ID").trim()));
            } catch (NumberFormatException e) {
                log.warn("BUGFLOW_JOB_USER_ID 不是有效数字，已忽略：{}", System.getenv("BUGFLOW_JOB_USER_ID"));
            }
        }
        CodexDispatchResult result = codexDispatchService.create(req);
        return "Orca 统筹派单完成：计划 #" + result.getPlan().getId() + "，" + result.getPlan().getSummary()
                + "，共 " + result.getPlan().getTotal() + " 条缺陷 / " + result.getPlan().getBatchCount() + " 批";
    }
}
