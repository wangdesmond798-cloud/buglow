package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.task.dto.CancelChangesResult;
import cn.bugflow.task.entity.FixChatMessage;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixChatMessageMapper;
import cn.bugflow.task.snapshot.ChangeSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

/** 取消某一轮任务在本机工作副本上的修改 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CancelChangesService {

    private final TaskService taskService;
    private final ChangeSnapshotService snapshotService;
    private final WorkspaceService workspaceService;
    private final BugMapper bugMapper;
    private final FixChatMessageMapper chatMessageMapper;

    public List<FixTask> fillCancelable(List<FixTask> tasks) {
        for (FixTask task : tasks) {
            task.setCancelable((TaskService.CANCELABLE.contains(task.getStatus())
                    || TaskService.SUPERSEDED.equals(task.getStatus())) && snapshotService.available(task));
        }
        return tasks;
    }

    public CancelChangesResult preview(Long taskId) {
        FixTask task = taskService.requireCancelable(taskId);
        return snapshotService.preview(task, workspaceOf(task));
    }

    public CancelChangesResult cancel(Long taskId, String token) {
        FixTask task = taskService.requireCancelable(taskId);
        return snapshotService.exclusive(task, () -> {
            FixTask fresh = taskService.requireCancelable(taskId);
            CancelChangesResult result = snapshotService.restore(fresh, workspaceOf(fresh), token);
            String files = result.getFiles().stream().map(CancelChangesResult.FileChange::getPath)
                    .collect(Collectors.joining("\n"));
            if (files.length() > 8000) {
                files = files.substring(0, 8000) + "\n...";
            }
            taskService.markChangesCancelled(taskId, files);
            snapshotService.markCancelled(fresh);
            try {
                FixChatMessage msg = new FixChatMessage();
                msg.setTaskId(taskId);
                msg.setRole("SYSTEM");
                msg.setContent("已取消本轮修改，相关文件已恢复到本轮执行前的状态。");
                msg.setChangedFiles(files.isEmpty() ? null : files);
                msg.setExecSucceeded(false);
                chatMessageMapper.insert(msg);
            } catch (Exception e) {
                log.warn("取消修改记录写入对话失败 taskId={} reason={}", taskId, e.getMessage());
            }
            result.setMessage(result.getFiles().isEmpty() ? "已取消本轮修改"
                    : "已取消本轮修改，还原 " + result.getFiles().size() + " 个文件");
            return result;
        });
    }

    private Path workspaceOf(FixTask task) {
        Bug bug = bugMapper.selectById(task.getBugId());
        String path = workspaceService.resolve(task.getUserId(), bug == null ? null : bug.getModuleId(),
                task.getWorkspace()).getLocalPath();
        return StringUtils.hasText(path) ? Path.of(path) : null;
    }
}
