package cn.bugflow.task.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.task.dto.CodexDispatchRequest;
import cn.bugflow.task.dto.CodexDispatchResult;
import cn.bugflow.task.entity.CodexDispatchPlan;
import cn.bugflow.task.service.CodexDispatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Codex 按模块/标题业务模块分批派单 */
@RestController
@RequestMapping("/api/codex-dispatch")
@RequiredArgsConstructor
public class CodexDispatchController {

    private final CodexDispatchService codexDispatchService;

    /** 生成按模块分批的派单计划，并按配置交由 Cursor 串行执行 */
    @PostMapping
    public R<CodexDispatchResult> create(@RequestBody(required = false) CodexDispatchRequest req) {
        return R.ok(codexDispatchService.create(req));
    }

    /** 派单计划列表（倒序，最多 50 条） */
    @GetMapping
    public R<List<CodexDispatchPlan>> list() {
        return R.ok(codexDispatchService.list());
    }

    /** 当前可派单缺陷标题中的业务模块分组（供按标题指定时快捷选择） */
    @GetMapping("/title-groups")
    public R<List<Map<String, Object>>> titleGroups(@RequestParam(defaultValue = "0") int level) {
        return R.ok(codexDispatchService.titleGroups(level));
    }

    /** 派单计划详情与执行进度 */
    @GetMapping("/{id}")
    public R<CodexDispatchResult> detail(@PathVariable Long id) {
        return R.ok(codexDispatchService.detail(id));
    }

    /** 手动启动“仅生成计划”的待执行项 */
    @PostMapping("/{id}/execute")
    public R<CodexDispatchResult> execute(@PathVariable Long id,
                                          @RequestParam(required = false) String acceptance) {
        return R.ok(codexDispatchService.execute(id, acceptance));
    }

    /** 取消执行中的派单计划 */
    @PostMapping("/{id}/cancel")
    public R<Void> cancel(@PathVariable Long id) {
        codexDispatchService.cancel(id);
        return R.ok();
    }
}
