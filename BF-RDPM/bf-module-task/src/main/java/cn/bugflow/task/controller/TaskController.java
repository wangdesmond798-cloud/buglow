package cn.bugflow.task.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.task.dto.ReviewRequest;
import cn.bugflow.task.dto.TaskQuery;
import cn.bugflow.task.dto.TaskCreateRequest;
import cn.bugflow.task.dto.TaskResultRequest;
import cn.bugflow.task.entity.FixResult;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.service.TaskService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;

    @PostMapping
    public R<FixTask> create(@Valid @RequestBody TaskCreateRequest request) {
        return R.ok(taskService.create(request));
    }

    @PostMapping("/{id}/assign")
    public R<FixTask> assign(@PathVariable Long id,
                             @RequestParam(defaultValue = "system") String actor) {
        return R.ok(taskService.assign(id, actor));
    }

    @GetMapping
    public R<java.util.List<FixTask>> list(TaskQuery query) {
        return R.ok(taskService.list(query));
    }

    @GetMapping("/next")
    public R<FixTask> next(@RequestParam(defaultValue = "cursor-executor") String executor) {
        return R.ok(taskService.claimNext(executor));
    }

    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id) {
        Map<String, Object> data = new HashMap<>();
        data.put("task", taskService.get(id));
        data.put("result", taskService.resultOf(id));
        return R.ok(data);
    }

    @PostMapping("/{id}/result")
    public R<FixResult> result(@PathVariable Long id, @Valid @RequestBody TaskResultRequest request) {
        return R.ok(taskService.submitResult(id, request));
    }

    @PostMapping("/{id}/review")
    public R<FixTask> review(@PathVariable Long id, @RequestBody ReviewRequest request) {
        return R.ok(taskService.review(id, request));
    }
}
