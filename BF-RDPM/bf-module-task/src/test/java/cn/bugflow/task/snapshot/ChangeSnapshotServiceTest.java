package cn.bugflow.task.snapshot;

import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.CancelChangesResult;
import cn.bugflow.task.entity.FixTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ChangeSnapshotServiceTest {

    @TempDir
    Path tmp;
    Path ws;
    ChangeSnapshotService service;

    @BeforeEach
    void setUp() throws IOException {
        ws = Files.createDirectories(tmp.resolve("ws"));
        service = new ChangeSnapshotService(tmp.resolve("store").toString());
    }

    private FixTask task(long id) {
        FixTask t = new FixTask();
        t.setId(id);
        t.setIdempotencyKey("k" + id);
        return t;
    }

    private void write(String rel, String s) throws IOException {
        Path f = ws.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, s);
    }

    private String read(String rel) throws IOException {
        return Files.readString(ws.resolve(rel));
    }

    private CancelChangesResult cancel(FixTask t) {
        String token = service.preview(t, ws).getToken();
        return service.exclusive(t, () -> service.restore(t, ws, token));
    }

    @Test
    void restoresOnlyThisRound() throws IOException {
        write("a.txt", "manual\r\n");
        write("b.txt", "b");
        write("c.txt", "c");
        FixTask t = task(1);
        var c = service.begin(t, ws, true);
        write("a.txt", "ai");
        Files.delete(ws.resolve("b.txt"));
        write("new/dir/中文.txt", "n");
        write("target/out.class", "x");
        service.finish(c);
        write("c.txt", "later");

        assertTrue(service.available(t));
        assertEquals(3, service.preview(t, ws).getFiles().size());
        cancel(t);
        assertEquals("manual\r\n", read("a.txt"));
        assertEquals("b", read("b.txt"));
        assertEquals("later", read("c.txt"));
        assertFalse(Files.exists(ws.resolve("new")));
        assertTrue(Files.exists(ws.resolve("target/out.class")));
    }

    @Test
    void mergesFollowUpRounds() throws IOException {
        write("a.txt", "0");
        FixTask t = task(1);
        var c = service.begin(t, ws, true);
        write("a.txt", "1");
        service.finish(c);
        String stale = service.preview(t, ws).getToken();
        c = service.begin(t, ws, false);
        write("a.txt", "2");
        service.finish(c);
        assertThrows(BizException.class, () -> service.restore(t, ws, stale));
        cancel(t);
        assertEquals("0", read("a.txt"));
    }

    @Test
    void conflictLeavesEverythingUntouched() throws IOException {
        write("a.txt", "0");
        write("b.txt", "0");
        FixTask t = task(1);
        var c = service.begin(t, ws, true);
        write("a.txt", "1");
        write("b.txt", "1");
        service.finish(c);
        write("b.txt", "other");
        assertFalse(service.preview(t, ws).isAllowed());
        assertThrows(BizException.class, () -> cancel(t));
        assertEquals("1", read("a.txt"));
        assertEquals("other", read("b.txt"));
    }

    @Test
    void legacyAndOverlappingRounds() throws IOException {
        write("a.txt", "0");
        FixTask legacy = task(9);
        var c = service.begin(legacy, ws, false);
        write("a.txt", "1");
        service.finish(c);
        assertFalse(service.available(legacy));

        FixTask t1 = task(1);
        FixTask t2 = task(2);
        var c1 = service.begin(t1, ws, true);
        var c2 = service.begin(t2, ws, true);
        assertThrows(BizException.class, () -> service.exclusive(t1, () -> null));
        write("a.txt", "2");
        service.finish(c1);
        service.finish(c2);
        assertFalse(service.preview(t1, ws).isAllowed());
        assertFalse(service.preview(t2, ws).isAllowed());
    }

    @Test
    void cancelledTaskRejectsFurtherRounds() throws IOException {
        FixTask t = task(1);
        var c = service.begin(t, ws, true);
        write("a.txt", "1");
        service.finish(c);
        cancel(t);
        // 状态未写回时允许重试
        assertTrue(service.preview(t, ws).isAllowed());
        service.markCancelled(t);
        assertFalse(service.available(t));
        assertThrows(BizException.class, () -> service.begin(t, ws, false));
    }

    private boolean run(Path dir, String... cmd) {
        try {
            Process p = new ProcessBuilder(new ArrayList<>(List.of(cmd))).directory(dir.toFile())
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void git(String... args) {
        List<String> cmd = new ArrayList<>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "core.autocrlf=false"));
        cmd.addAll(List.of(args));
        assertTrue(run(ws, cmd.toArray(String[]::new)));
    }

    @Test
    void gitIgnoresBuildOutputAndDetectsCommit() throws IOException {
        assumeTrue(run(ws, "git", "--version"));
        git("init");
        write(".gitignore", "build/\n");
        write("a.txt", "0");
        git("add", ".");
        git("commit", "-m", "init");

        FixTask t1 = task(1);
        var c = service.begin(t1, ws, true);
        write("a.txt", "1");
        write("build/x", "x");
        service.finish(c);
        assertEquals(1, cancel(t1).getFiles().size());
        assertEquals("0", read("a.txt"));

        FixTask t2 = task(2);
        c = service.begin(t2, ws, true);
        write("a.txt", "2");
        service.finish(c);
        git("commit", "-am", "fix");
        assertFalse(service.preview(t2, ws).isAllowed());
    }

    @Test
    void svnIgnoresBuildOutputAndDetectsCommit() throws IOException {
        assumeTrue(run(tmp, "svnadmin", "--version", "--quiet"));
        Path repo = tmp.resolve("repo");
        assertTrue(run(tmp, "svnadmin", "create", repo.toString()));
        assertTrue(run(tmp, "svn", "checkout", repo.toUri().toString(), ws.toString()));
        write("a.txt", "0");
        assertTrue(run(ws, "svn", "add", "a.txt"));
        assertTrue(run(ws, "svn", "propset", "svn:ignore", "build", "."));
        assertTrue(run(ws, "svn", "commit", "-m", "init"));

        FixTask t1 = task(1);
        var c = service.begin(t1, ws, true);
        write("a.txt", "11");
        write("pkg/n.txt", "n");
        write("build/x", "x");
        service.finish(c);
        assertEquals(2, cancel(t1).getFiles().size());
        assertEquals("0", read("a.txt"));

        FixTask t2 = task(2);
        c = service.begin(t2, ws, true);
        write("a.txt", "222");
        service.finish(c);
        assertTrue(run(ws, "svn", "commit", "-m", "fix"));
        assertFalse(service.preview(t2, ws).isAllowed());
    }
}
