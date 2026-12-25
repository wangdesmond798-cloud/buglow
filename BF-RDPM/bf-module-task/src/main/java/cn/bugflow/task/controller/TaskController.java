package cn.bugflow.task.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.task.dto.AutoFixResult;
import cn.bugflow.task.dto.BatchFixRequest;
import cn.bugflow.task.dto.BatchFixResult;
import cn.bugflow.task.dto.ChatRequest;
import cn.bugflow.task.dto.ChatResponse;
import cn.bugflow.task.dto.ReviewRequest;
import cn.bugflow.task.dto.ReworkRequest;
import cn.bugflow.task.dto.TaskQuery;
import cn.bugflow.task.dto.TaskCreateRequest;
import cn.bugflow.task.dto.TaskResultRequest;
import cn.bugflow.task.entity.FixBatch;
import cn.bugflow.task.entity.FixChatMessage;
import cn.bugflow.task.entity.FixResult;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.service.AutoFixService;
import cn.bugflow.task.service.BatchFixService;
import cn.bugflow.task.service.ChatService;
import cn.bugflow.task.service.TaskService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;
    private final AutoFixService autoFixService;
    private final ChatService chatService;
    private final BatchFixService batchFixService;

    /** 缺陷一键自动修复：建任务、建分支、执行修改、回传结果 */
    @PostMapping("/auto-fix")
    public R<AutoFixResult> autoFix(@RequestBody Map<String, Object> req) {
        Object bugIdValue = req == null ? null : req.get("bugId");
        if (bugIdValue == null) {
            return R.fail(400, "bugId 不能为空");
        }
        Long bugId = Long.valueOf(String.valueOf(bugIdValue));
        List<String> acceptance = new ArrayList<>();
        Object acceptanceValue = req.get("acceptance");
        if (acceptanceValue instanceof List<?> list) {
            for (Object item : list) {
                if (item != null && !String.valueOf(item).isBlank()) {
                    acceptance.add(String.valueOf(item).trim());
                }
            }
        }
        return R.ok(autoFixService.autoFix(bugId, acceptance));
    }

    /** 批量修复：一次提交多个缺陷，单线程串行执行，返回批次供轮询进度 */
    @PostMapping("/batch-fix")
    public R<BatchFixResult> batchFix(@Valid @RequestBody BatchFixRequest request) {
        return R.ok(batchFixService.create(request));
    }

    /** 批量修复批次详情（含每个缺陷的状态与结果） */
    @GetMapping("/batch-fix/{batchId}")
    public R<BatchFixResult> batchDetail(@PathVariable Long batchId) {
        return R.ok(batchFixService.detail(batchId));
    }

    /** 批量修复批次列表（最近 50 条） */
    @GetMapping("/batch-fix")
    public R<List<FixBatch>> batchList() {
        return R.ok(batchFixService.list());
    }

    /** 取消批量修复：正在执行的一项完成后停止，剩余项标记取消 */
    @PostMapping("/batch-fix/{batchId}/cancel")
    public R<Void> batchCancel(@PathVariable Long batchId) {
        batchFixService.cancel(batchId);
        return R.ok();
    }

    /** 人工复核结果不对：基于原任务重新修改，带上复核意见并保留历史任务 */
    @PostMapping("/{id}/rework")
    public R<AutoFixResult> rework(@PathVariable Long id,
                                   @RequestBody(required = false) ReworkRequest request) {
        return R.ok(autoFixService.rework(id, request));
    }

    /** 对话历史：查看某次修复任务中 AI 改了什么、如何改 */
    @GetMapping("/{id}/chat")
    public R<List<FixChatMessage>> chatHistory(@PathVariable Long id) {
        return R.ok(chatService.history(id));
    }

    /** 对话追问：在同一 Cursor 会话中追加修改条件 */
    @PostMapping("/{id}/chat")
    public R<ChatResponse> chat(@PathVariable Long id, @RequestBody ChatRequest request) {
        return R.ok(chatService.send(id, request));
    }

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
