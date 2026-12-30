package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.task.dto.ChatRequest;
import cn.bugflow.task.dto.TaskProgress;
import cn.bugflow.task.entity.FixChatMessage;
import cn.bugflow.task.entity.FixTask;
import cn.bugflow.task.mapper.FixChatMessageMapper;
import cn.bugflow.task.mapper.FixTaskMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatStepTest {

    @Mock
    private FixChatMessageMapper chatMessageMapper;
    @Mock
    private TaskExtraStore store;
    @Mock
    private FixTaskMapper taskMapper;
    @Mock
    private TaskService taskService;
    @Mock
    private AiExecutorRouter executorRouter;
    @Mock
    private com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    @Mock
    private WorkspaceService workspaceService;
    @Mock
    private cn.bugflow.bug.mapper.BugMapper bugMapper;
    @Mock
    private cn.bugflow.task.snapshot.ChangeSnapshotService snapshotService;
    @Mock
    private WorkspaceQueue queue;
    @Mock
    private TaskProgressService progressService;

    @InjectMocks
    private TaskProgressService targetProgress;

    @InjectMocks
    private ChatService chatService;

    @Test
    void stepsAreRecordedIntoChatOnce() {
        FixTask task = new FixTask();
        task.setId(7L);
        task.setBugId(11L);
        Bug bug = new Bug();
        bug.setId(11L);

        targetProgress.open(task, bug, false, null);
        targetProgress.start(7L);
        targetProgress.step(7L, "正在 Orca 创建隔离的工作树");
        targetProgress.step(7L, "正在 Orca 创建隔离的工作树"); // 去重
        targetProgress.step(7L, "AI 已启动，正在修复");
        targetProgress.finish(7L, true, "修复完成"); // 结束摘要不重复写 STEP

        ArgumentCaptor<FixChatMessage> captor = ArgumentCaptor.forClass(FixChatMessage.class);
        verify(chatMessageMapper, times(2)).insert(captor.capture());
        assertEquals(List.of("正在 Orca 创建隔离的工作树", "AI 已启动，正在修复"),
                captor.getAllValues().stream().map(FixChatMessage::getContent).toList());
        assertTrue(captor.getAllValues().stream().allMatch(m -> "STEP".equals(m.getRole())));
        List<TaskProgress.Step> steps = targetProgress.get(7L).getSteps();
        assertEquals(4, steps.size()); // 开始执行 + 2 条对话步骤 + 结束摘要
        assertEquals("修复完成", steps.get(steps.size() - 1).getText());
    }

    @Test
    void historyIncludesLegacyProgressSteps() {
        FixTask task = new FixTask();
        task.setId(7L);
        when(taskService.requireOwned(7L)).thenReturn(task);
        FixChatMessage user = new FixChatMessage();
        user.setId(1L);
        user.setRole("USER");
        user.setContent("修复缺陷 #11");
        user.setCreatedAt(LocalDateTime.of(2026, 12, 29, 15, 36, 0));
        FixChatMessage assistant = new FixChatMessage();
        assistant.setId(2L);
        assistant.setRole("ASSISTANT");
        assistant.setContent("已修复");
        assistant.setCreatedAt(LocalDateTime.of(2026, 12, 29, 15, 36, 20));
        when(chatMessageMapper.selectList(any())).thenReturn(List.of(user, assistant));
        long at = Instant.ofEpochMilli(LocalDateTime.of(2026, 12, 29, 15, 36, 10)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()).toEpochMilli();
        when(store.progress(7L)).thenReturn(List.of(new TaskProgress.Step(at, "正在调用 orca")));

        List<FixChatMessage> history = chatService.history(7L);
        assertEquals(3, history.size());
        assertEquals(List.of("USER", "STEP", "ASSISTANT"),
                history.stream().map(FixChatMessage::getRole).toList());
        assertEquals("正在调用 orca", history.get(1).getContent());
    }

    @Test
    void historyDoesNotDuplicateStepsWhenChatAlreadyHasThem() {
        FixTask task = new FixTask();
        task.setId(8L);
        when(taskService.requireOwned(8L)).thenReturn(task);
        FixChatMessage step = new FixChatMessage();
        step.setId(1L);
        step.setRole("STEP");
        step.setContent("正在调用 orca");
        when(chatMessageMapper.selectList(any())).thenReturn(List.of(step));

        List<FixChatMessage> history = chatService.history(8L);
        assertEquals(1, history.size());
        verify(store, never()).progress(anyLong());
    }

    @Test
    void chatRejectsTaskBelongingToAnotherAccount() {
        when(taskService.requireOwned(9L))
                .thenThrow(new cn.bugflow.framework.common.BizException(404, "任务不存在或不属于当前账号"));
        ChatRequest req = new ChatRequest();
        req.setMessage("继续修改");
        assertThrows(cn.bugflow.framework.common.BizException.class, () -> chatService.history(9L));
        assertThrows(cn.bugflow.framework.common.BizException.class, () -> chatService.send(9L, req));
        verify(chatMessageMapper, never()).selectList(any());
    }
}
