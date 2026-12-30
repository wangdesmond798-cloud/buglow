package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.task.dto.TaskProgress;
import cn.bugflow.task.entity.FixChatMessage;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixChatMessageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** 本机执行中任务的实时步骤；执行期间放在内存，结束后一次性落库，同时实时写入 AI 对话 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaskProgressService {

    private static final int MAX_STEPS = 400;
    private static final long KEEP_MS = 10 * 60 * 1000L;

    private final TaskExtraStore store;
    private final FixChatMessageMapper chatMessageMapper;
    private final Map<Long, Live> live = new ConcurrentHashMap<>();

    private static final class Live {
        Long userId;
        WorkspaceQueue.Ticket ticket;
        final TaskProgress data = new TaskProgress();
    }

    public void open(FixTask task, Bug bug, boolean rework, WorkspaceQueue.Ticket ticket) {
        purge();
        Live l = new Live();
        l.userId = task.getUserId();
        l.ticket = ticket;
        l.data.setTaskId(task.getId());
        l.data.setBugId(task.getBugId());
        l.data.setSourceBugId(bug.getSourceBugId());
        l.data.setBugTitle(bug.getTitle());
        l.data.setRework(rework);
        l.data.setState("QUEUED");
        l.data.setStartedAt(System.currentTimeMillis());
        live.put(task.getId(), l);
    }

    public void start(Long taskId) {
        Live l = live.get(taskId);
        if (l == null) {
            return;
        }
        synchronized (l) {
            l.data.setState("RUNNING");
            l.data.setStartedAt(System.currentTimeMillis());
        }
        append(taskId, "开始执行", false);
    }

    /** 记录执行步骤，并同步写入 AI 对话（无 live 记录的同步追问也会写入） */
    public void step(Long taskId, String text) {
        append(taskId, text, true);
    }

    private void append(Long taskId, String text, boolean toChat) {
        if (!StringUtils.hasText(text)) {
            return;
        }
        String t = text.length() > 400 ? text.substring(0, 400) + "…" : text;
        Live l = live.get(taskId);
        if (l != null) {
            synchronized (l) {
                if (t.equals(l.data.getLatestStep())) {
                    return;
                }
                List<TaskProgress.Step> steps = l.data.getSteps();
                steps.add(new TaskProgress.Step(System.currentTimeMillis(), t));
                if (steps.size() > MAX_STEPS) {
                    steps.remove(1);
                }
                l.data.setLatestStep(t);
            }
        }
        if (toChat) {
            saveStepToChat(taskId, t);
        }
    }

    private void saveStepToChat(Long taskId, String text) {
        try {
            FixChatMessage msg = new FixChatMessage();
            msg.setTaskId(taskId);
            msg.setRole("STEP");
            msg.setContent(text);
            chatMessageMapper.insert(msg);
        } catch (Exception e) {
            // 步骤落对话失败不影响修复主流程，进度仍保留在内存与 fix_task_extra
            log.warn("记录执行步骤到对话失败 taskId={} reason={}", taskId, e.getMessage());
        }
    }

    public void finish(Long taskId, boolean succeeded, String message) {
        Live l = live.get(taskId);
        if (l == null) {
            return;
        }
        // 结束摘要由 AutoFixService 单独写为 ASSISTANT 消息，这里只更新进度视图
        append(taskId, message, false);
        List<TaskProgress.Step> steps;
        synchronized (l) {
            steps = new ArrayList<>(l.data.getSteps());
        }
        store.saveProgress(taskId, steps);
        synchronized (l) {
            l.data.setState("DONE");
            l.data.setSucceeded(succeeded);
            l.data.setMessage(message);
            l.data.setFinishedAt(System.currentTimeMillis());
            l.ticket = null;
        }
    }

    /** 当前账号在本机排队、执行中和刚结束的任务（不含完整步骤） */
    public List<TaskProgress> active(Long userId) {
        purge();
        return live.values().stream()
                .filter(l -> Objects.equals(l.userId, userId))
                .map(l -> copy(l, false))
                .sorted(Comparator.comparing(TaskProgress::getTaskId))
                .toList();
    }

    public List<FixTask> fillRunState(List<FixTask> tasks) {
        for (FixTask t : tasks) {
            Live l = live.get(t.getId());
            if (l != null) {
                synchronized (l) {
                    if (!"DONE".equals(l.data.getState())) {
                        t.setRunState(l.data.getState());
                    }
                }
            }
        }
        return tasks;
    }

    public TaskProgress get(Long taskId) {
        Live l = live.get(taskId);
        if (l != null) {
            return copy(l, true);
        }
        TaskProgress p = new TaskProgress();
        p.setTaskId(taskId);
        p.setState("DONE");
        p.setSteps(store.progress(taskId));
        return p;
    }

    private TaskProgress copy(Live l, boolean withSteps) {
        TaskProgress p = new TaskProgress();
        WorkspaceQueue.Ticket ticket;
        synchronized (l) {
            TaskProgress d = l.data;
            p.setTaskId(d.getTaskId());
            p.setBugId(d.getBugId());
            p.setSourceBugId(d.getSourceBugId());
            p.setBugTitle(d.getBugTitle());
            p.setState(d.getState());
            p.setRework(d.isRework());
            p.setStartedAt(d.getStartedAt());
            p.setFinishedAt(d.getFinishedAt());
            p.setSucceeded(d.getSucceeded());
            p.setMessage(d.getMessage());
            p.setLatestStep(d.getLatestStep());
            if (withSteps) {
                p.setSteps(new ArrayList<>(d.getSteps()));
            }
            ticket = l.ticket;
        }
        if (ticket != null && "QUEUED".equals(p.getState())) {
            p.setAhead(ticket.ahead());
        }
        return p;
    }

    private void purge() {
        long now = System.currentTimeMillis();
        live.values().removeIf(l -> {
            synchronized (l) {
                return l.data.getFinishedAt() != null && now - l.data.getFinishedAt() > KEEP_MS;
            }
        });
    }
}
