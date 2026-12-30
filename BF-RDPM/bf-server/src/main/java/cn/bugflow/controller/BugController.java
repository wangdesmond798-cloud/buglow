package cn.bugflow.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.bug.dto.BugQuery;
import cn.bugflow.bug.dto.BugStats;
import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.BugHistory;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.bug.service.BugHistoryService;
import cn.bugflow.bug.service.BugService;
import cn.bugflow.bug.service.SyncService;
import cn.bugflow.task.service.TaskService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/bugs")
@RequiredArgsConstructor
public class BugController {

    private final BugService bugService;
    private final TaskService taskService;
    private final SyncService syncService;
    private final BugHistoryService bugHistoryService;
    private final cn.bugflow.task.service.TaskProgressService progressService;

    /** 重新打开已修复或已解决的缺陷（仅本地状态，不同步禅道） */
    @PostMapping("/{id}/reopen")
    public R<Void> reopen(@PathVariable Long id) {
        bugService.detail(id);
        taskService.reopenBug(id);
        return R.ok();
    }

    @GetMapping
    public R<?> list(BugQuery query) {
        return R.ok(bugService.list(query));
    }

    /** 列表顶部统计，入参与缺陷列表一致 */
    @GetMapping("/stats")
    public R<BugStats> stats(BugQuery query) {
        return R.ok(bugService.stats(query));
    }

    @GetMapping("/{id}")
    public R<Bug> detail(@PathVariable Long id) {
        return R.ok(bugService.detail(id));
    }

    @GetMapping("/{id}/tasks")
    public R<List<FixTask>> tasks(@PathVariable Long id) {
        return R.ok(progressService.fillRunState(taskService.byBug(id)));
    }

    /** 禅道操作历史与评论（从本地缓存读取） */
    @GetMapping("/{id}/history")
    public R<List<BugHistory>> history(@PathVariable Long id) {
        Bug bug = bugService.detail(id);
        return R.ok(bugHistoryService.listByBug(bug.getSourceBugId()));
    }

    /** 立即从禅道补拉该缺陷的操作历史与评论 */
    @PostMapping("/{id}/history/sync")
    public R<List<BugHistory>> syncHistory(@PathVariable Long id) {
        return R.ok(syncService.syncHistoryForBug(id));
    }

    @PostMapping("/{id}/ignore")
    public R<Void> ignore(@PathVariable Long id) {
        bugService.markIgnored(id);
        return R.ok();
    }

    @PostMapping("/{id}/resolve")
    public R<Void> resolve(@PathVariable Long id) {
        bugService.markResolved(id);
        return R.ok();
    }

    /** 标记本地 AI 已解决（仅本地状态，不同步禅道） */
    @PostMapping("/{id}/local-ai-resolved")
    public R<Void> markLocalAiResolved(@PathVariable Long id) {
        bugService.markLocalAiResolved(id);
        taskService.markLocalAiResolvedByBug(id);
        return R.ok();
    }
}
