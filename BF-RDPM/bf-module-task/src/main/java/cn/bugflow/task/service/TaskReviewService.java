package cn.bugflow.task.service;

import cn.bugflow.framework.audit.AuditLog;
import cn.bugflow.framework.audit.AuditLogMapper;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.ReviewPackage;
import cn.bugflow.task.dto.ReviewRequest;
import cn.bugflow.task.dto.TaskComment;
import cn.bugflow.task.entity.FixChatMessage;
import cn.bugflow.task.entity.FixResult;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixChatMessageMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 变更包、验收勾选、复核与任务留言 */
@Service
@RequiredArgsConstructor
public class TaskReviewService {

    private final TaskService taskService;
    private final TaskExtraStore store;
    private final FixChatMessageMapper chatMapper;
    private final AuditLogMapper auditMapper;

    public ReviewPackage build(FixTask task, FixResult result) {
        return result == null ? null : build(task, result, store.checks(task.getId()));
    }

    private ReviewPackage build(FixTask task, FixResult result, List<String> checked) {
        StringBuilder summary = new StringBuilder(result.getTestSummary() == null ? "" : result.getTestSummary());
        Set<String> files = new LinkedHashSet<>(ReviewPackageBuilder.parseFiles(result.getChangedFiles()));
        // 结果回传之后的对话追问也属于本轮改动
        if (result.getCreatedAt() != null) {
            List<FixChatMessage> followUps = chatMapper.selectList(Wrappers.<FixChatMessage>lambdaQuery()
                    .eq(FixChatMessage::getTaskId, task.getId())
                    .eq(FixChatMessage::getRole, "ASSISTANT")
                    .eq(FixChatMessage::getExecSucceeded, true)
                    .gt(FixChatMessage::getCreatedAt, result.getCreatedAt().plusSeconds(5))
                    .orderByAsc(FixChatMessage::getId));
            for (FixChatMessage m : followUps) {
                files.addAll(ReviewPackageBuilder.parseFiles(m.getChangedFiles()));
                if (StringUtils.hasText(m.getContent())) {
                    summary.append("\n\n").append(m.getContent());
                }
            }
        }
        boolean succeeded = Integer.valueOf(1).equals(result.getTestPassed())
                || Set.of("LOCAL_FIXED", "REVIEWING", "FIXED").contains(task.getStatus());
        return ReviewPackageBuilder.build(task.getBugTitle(), summary.toString(), String.join("\n", files),
                succeeded, task.getAcceptance(), checked);
    }

    public ReviewPackage saveChecks(Long taskId, List<String> ids) {
        FixTask task = taskService.requireReviewable(taskId);
        FixResult result = taskService.resultOf(taskId);
        if (result == null) {
            throw new BizException(409, "任务还没有修复结果");
        }
        ReviewPackage p = build(taskService.get(task.getId()), result, ids == null ? List.of() : ids);
        store.saveChecks(taskId, checkedIds(p));
        return p;
    }

    @Transactional
    public FixTask review(Long taskId, ReviewRequest req) {
        FixTask task = taskService.requireReviewable(taskId);
        boolean approved = Boolean.TRUE.equals(req.getApproved());
        String comment = req.getComment() == null ? "" : req.getComment().trim();
        String kind = approved ? "APPROVE" : "REJECT";
        String note = comment;
        FixResult result = taskService.resultOf(taskId);
        if (result != null) {
            List<String> ids = req.getChecks() != null ? req.getChecks() : store.checks(taskId);
            ReviewPackage p = ReviewPackageBuilder.build(null, "", "", true, task.getAcceptance(), ids);
            List<String> checked = checkedIds(p);
            if (req.getChecks() != null && store.isReady()) {
                store.saveChecks(taskId, checked);
            }
            if (approved && checked.size() < p.getChecks().size()) {
                if (!Boolean.TRUE.equals(req.getForce())) {
                    throw new BizException(400, "还有 " + (p.getChecks().size() - checked.size())
                            + " 项验收未勾选，请全部确认或选择强制通过");
                }
                kind = "FORCE_APPROVE";
            }
            note = (comment.isEmpty() ? "" : comment + "\n") + "验收项已确认 " + checked.size() + "/" + p.getChecks().size();
        }
        return taskService.review(taskId, req, kind, note);
    }

    public List<TaskComment> addComment(Long taskId, String content) {
        taskService.requireOwned(taskId);
        store.addComment(taskId, content);
        return comments(taskId);
    }

    /** 留言与复核意见；功能上线前的复核意见从审计日志补齐 */
    public List<TaskComment> comments(Long taskId) {
        List<TaskComment> list = new ArrayList<>(store.comments(taskId));
        boolean recorded = list.stream().anyMatch(c -> !"COMMENT".equals(c.getKind()) && !"SYSTEM".equals(c.getKind()));
        if (recorded) {
            return list;
        }
        for (AuditLog log : auditMapper.selectList(Wrappers.<AuditLog>lambdaQuery()
                .eq(AuditLog::getTargetType, "FIX_TASK")
                .eq(AuditLog::getTargetId, taskId)
                .in(AuditLog::getAction, List.of("TASK_APPROVE", "TASK_REJECT"))
                .orderByAsc(AuditLog::getId))) {
            TaskComment c = new TaskComment();
            c.setId(-log.getId());
            c.setTaskId(taskId);
            c.setKind("TASK_APPROVE".equals(log.getAction()) ? "APPROVE" : "REJECT");
            c.setAuthor("复核人");
            c.setContent(log.getDetail() == null ? "" : log.getDetail());
            c.setCreatedAt(log.getCreatedAt());
            list.add(c);
        }
        list.sort(Comparator.comparing(TaskComment::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder())));
        return list;
    }

    private static List<String> checkedIds(ReviewPackage p) {
        return p.getChecks().stream().filter(ReviewPackage.Check::isChecked).map(ReviewPackage.Check::getId).toList();
    }
}
