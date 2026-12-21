package cn.bugflow.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.bug.dto.BugQuery;
import cn.bugflow.bug.dto.BugStats;
import cn.bugflow.bug.entity.Bug;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.bug.service.BugService;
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
        return R.ok(taskService.byBug(id));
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
}
