package cn.bugflow.system.job;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.system.service.NotifyService;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixTaskMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 修复任务超时巡检：超时任务退回待处理，并生成消息提醒 */
@Component
@RequiredArgsConstructor
public class FixTaskTimeoutJobHandler implements JobHandler {
    /** 仅真正占用本地工作副本的状态算进行中；LOCAL_FIXED / REVIEWING 为已完成待复核，不参与超时退回 */
    private static final Set<String> ACTIVE = Set.of("CREATED", "ASSIGNED", "FIXING");

    private final FixTaskMapper taskMapper;
    private final BugMapper bugMapper;
    private final NotifyService notifyService;
    private final cn.bugflow.task.service.TaskService taskService;

    @Override
    public String name() {
        return "fixTaskTimeoutJob";
    }

    @Override
    public String execute(String param) {
        List<FixTask> tasks = taskMapper.selectList(Wrappers.<FixTask>lambdaQuery()
                .in(FixTask::getStatus, ACTIVE)
                .lt(FixTask::getTimeoutAt, LocalDateTime.now()));
        if (tasks != null) {
            // 本机仍在执行的任务（如自动重试拉长了耗时）不退回，等执行结束写回结果
            tasks = tasks.stream().filter(t -> !taskService.isRunning(t.getId())).toList();
        }
        if (tasks == null || tasks.isEmpty()) {
            return "没有超时的修复任务";
        }
        for (FixTask task : tasks) {
            task.setStatus("PENDING");
            taskMapper.updateById(task);
            Bug bug = bugMapper.selectById(task.getBugId());
            if (bug != null) {
                bug.setFixStatus("PENDING");
                bugMapper.updateById(bug);
            }
        }
        int sent = notifyService.sendToAllActiveUsers(
                "FIX_TASK_TIMEOUT",
                Map.of("count", tasks.size()),
                "有 ${count} 条修复任务已超时并退回待处理，请重新指派。",
                2);
        return "已处理超时任务 " + tasks.size() + " 条，提醒 " + sent + " 位用户";
    }
}
