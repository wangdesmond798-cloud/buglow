package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.task.dto.ReviewPackage;
import cn.bugflow.task.entity.FixTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TaskWorkflowTest {

    @TempDir
    Path dir;

    private static FixTask task(long id, long bug, String status) {
        FixTask t = new FixTask();
        t.setId(id);
        t.setBugId(bug);
        t.setStatus(status);
        return t;
    }

    @Test
    void reviewPackageSplitsSections() {
        String summary = "我先看一下代码。\n## 修改\n- 增加空值判断\n\n**变更文件：**\n- `src/A.java`\n\n### 验证建议\n1. 提交空订单\n2. 提交正常订单";
        ReviewPackage p = ReviewPackageBuilder.build("空指针", summary, "", true,
                "不再报错; 补充测试; 返工任务：上一轮任务 #3; 返工原因：旧意见; 返工任务：上一轮任务 #4; 返工原因：新意见; 补充",
                List.of("c2"));
        assertEquals("- 增加空值判断", p.getSummary());
        assertEquals(List.of("src/A.java"), p.getFiles());
        assertEquals("summary", p.getFilesSource());
        assertEquals("提交空订单", p.getTestPoints().get(0));
        assertEquals(List.of("不再报错", "补充测试", "已处理本轮返工意见：新意见; 补充"),
                p.getChecks().stream().map(ReviewPackage.Check::getText).toList());
        assertTrue(p.getChecks().get(1).isChecked());
    }

    @Test
    void reviewPackageDefaults() {
        ReviewPackage p = ReviewPackageBuilder.build("t", "已修复", "M a/B.java\n?? c.sql\nR x.java -> y.java", true, "", null);
        assertEquals(List.of("a/B.java", "c.sql", "y.java"), p.getFiles());
        assertEquals(2, p.getChecks().size());
        assertTrue(p.getRisks().stream().anyMatch(r -> r.contains("数据库")));
    }

    @Test
    void gateAndQuota() {
        Bug b = new Bug();
        b.setFixStatus("LOCAL_FIXED");
        assertNull(FixGate.blockReason(b));
        b.setFixStatus("RESOLVED");
        assertNotNull(FixGate.blockReason(b));
        b.setPriority("高");
        assertEquals(1, FixGate.priorityRank(b));
        assertTrue(FixGate.isQuotaExhausted("You've hit your usage limit"));
        assertFalse(FixGate.isQuotaExhausted("Connection lost"));
    }

    @Test
    void chainAndGrouping() {
        FixTask a = task(1, 10, "FAILED"), b = task(2, 10, "LOCAL_FIXED"), c = task(3, 10, "CANCELLED");
        List<FixTask> chain = List.of(task(1, 10, "FAILED"), task(2, 10, "LOCAL_FIXED"), task(3, 10, "CANCELLED"));
        for (FixTask t : List.of(a, b, c)) {
            TaskService.applyChain(t, chain);
        }
        assertEquals("SUPERSEDED", a.getStatus());
        assertEquals(2L, a.getSupersededBy());
        assertEquals("LOCAL_FIXED", b.getStatus());
        assertEquals(3, c.getRound());
        assertEquals(List.of(5L, 1L, 4L), TaskService.groupByBug(List.of(task(1, 10, ""), task(4, 20, ""), task(5, 10, "")))
                .stream().map(FixTask::getId).toList());
    }

    @Test
    void queueSerializesSameWorkspace() throws Exception {
        WorkspaceQueue q = new WorkspaceQueue();
        WorkspaceQueue.Ticket first = q.acquire(dir.toString());
        assertNull(q.tryAcquire(dir.resolve("sub").toString()));
        WorkspaceQueue.Ticket other = q.tryAcquire(dir.resolveSibling("other-ws").toString());
        assertNotNull(other);
        other.release();
        WorkspaceQueue.Ticket second = q.reserve(dir.toString());
        WorkspaceQueue.Ticket third = q.reserve(dir.toString());
        assertEquals(2, third.ahead());
        List<Integer> order = java.util.Collections.synchronizedList(new ArrayList<>());
        Thread t3 = new Thread(() -> { third.await(); order.add(3); third.release(); });
        Thread t2 = new Thread(() -> { second.await(); order.add(2); second.release(); });
        t3.start();
        t2.start();
        first.release();
        t2.join(5000);
        t3.join(5000);
        assertEquals(List.of(2, 3), order);
    }

    @Test
    void journalRecoversOnlyDeadProcess() throws Exception {
        RunJournal old = new RunJournal(dir.toString());
        old.add(RunJournal.TASK, 1L, "k1");
        old.add(RunJournal.BATCH, 2L, "k2");
        old.remove(RunJournal.BATCH, 2L);
        old.close();
        RunJournal now = new RunJournal(dir.toString());
        now.add(RunJournal.TASK, 9L, "k9");
        List<RunJournal.Entry> seen = new ArrayList<>();
        now.recover(e -> { seen.add(e); return false; });
        now.recover(seen::add);
        now.recover(seen::add);
        assertEquals(List.of(new RunJournal.Entry("TASK", 1L, "k1"), new RunJournal.Entry("TASK", 1L, "k1")), seen);
        now.remove(RunJournal.TASK, 9L);
    }

    @Test
    void streamKeepsOnlyResult() {
        List<String> steps = new ArrayList<>();
        CursorStream s = new CursorStream("F:\\ws", steps::add);
        s.accept("{\"type\":\"system\",\"subtype\":\"init\",\"model\":\"auto\"}");
        s.accept("{\"type\":\"tool_call\",\"subtype\":\"started\",\"tool_call\":{\"editToolCall\":{\"args\":{\"path\":\"F:\\\\ws\\\\src\\\\A.java\"}}}}");
        s.accept("{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"完成\"}]}}");
        String result = "{\"type\":\"result\",\"subtype\":\"success\",\"result\":\"ok\"}";
        s.accept(result);
        assertEquals(result, s.output());
        assertEquals(List.of("src/A.java"), s.editedFiles());
        assertEquals(3, steps.size());

        CursorStream failed = new CursorStream("F:\\ws", steps::add);
        failed.accept("{\"type\":\"user\"}");
        failed.accept("usage limit reached");
        assertEquals("usage limit reached\n", failed.output());
    }
}
