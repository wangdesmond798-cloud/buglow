package cn.bugflow.task.snapshot;

import cn.bugflow.framework.common.BizException;
import cn.bugflow.task.dto.CancelChangesResult;
import cn.bugflow.task.entity.FixTask;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 记录每个任务在本机工作副本上的实际文件改动，并支持按任务整体还原。
 * 快照只保存在本机，不写共享数据库。
 */
@Slf4j
@Service
public class ChangeSnapshotService {

    private static final String READY = "READY";
    private static final String RUNNING = "RUNNING";
    private static final String BROKEN = "BROKEN";
    private static final String RESTORED = "RESTORED";
    private static final String CANCELLED = "CANCELLED";
    private static final int MAX_CHANGES = 1000;

    public static class Change {
        public String path;
        /** null 表示文件不存在 */
        public String before;
        public String after;
        /** 本轮结束时该文件在版本控制中处于未提交状态 */
        public boolean dirtyAfter;
    }

    public static class Manifest {
        public Long taskId;
        public String taskKey;
        public String workspace;
        public String vcs;
        public String state;
        public String reason;
        public int version;
        public List<Change> changes = new ArrayList<>();
        public Set<String> createdDirs = new LinkedHashSet<>();
    }

    /** 一次 AI 执行期间的采集 */
    public static final class Capture {
        private final String wsKey;
        private final Path workspace;
        private volatile boolean overlapped;
        private Manifest manifest;
        private WorkspaceCache cache;
        private WorkspaceCache.Scan before;
        private VcsStatus vcsBefore;
        private boolean finished;

        private Capture(Path workspace) {
            this.workspace = workspace;
            this.wsKey = VcsStatus.key(workspace.toString());
        }
    }

    private record Plan(String path, String current, String target, String conflict) { }

    private final Path root;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final Object lock = new Object();
    private final List<Capture> active = new ArrayList<>();
    private final Set<String> restoring = new HashSet<>();
    private final Map<String, WorkspaceCache> caches = new HashMap<>();
    private final Map<String, Object> cacheLocks = new HashMap<>();

    public ChangeSnapshotService(@Value("${ai.cursor.snapshot-dir:${user.home}/.bugflow/fix-snapshots}") String dir) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    /**
     * 开始采集。create=true 用于新任务的首轮；create=false 只为已有快照的任务追加记录。
     * 采集失败不影响修复本身，只会让该任务无法自动还原。
     */
    public Capture begin(FixTask task, Path workspace, boolean create) {
        Capture c = new Capture(workspace.toAbsolutePath().normalize());
        boolean alone;
        synchronized (lock) {
            while (restoring.stream().anyMatch(k -> overlaps(k, c.wsKey))) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new BizException("等待工作副本还原时被中断");
                }
            }
            alone = true;
            for (Capture other : active) {
                if (overlaps(other.wsKey, c.wsKey)) {
                    other.overlapped = true;
                    c.overlapped = true;
                    alone = false;
                }
            }
            active.add(c);
        }
        try {
            Manifest m = load(task);
            if (m == null) {
                if (!create) {
                    return c;
                }
                m = new Manifest();
                m.taskId = task.getId();
                m.taskKey = task.getIdempotencyKey();
                m.workspace = c.workspace.toString();
            } else if (RESTORED.equals(m.state) || CANCELLED.equals(m.state)) {
                release(c);
                throw new BizException(409, "该任务的修改已取消，不能继续修改");
            } else if (BROKEN.equals(m.state)) {
                return c;
            } else if (RUNNING.equals(m.state)) {
                markBroken(m, "上一轮执行被中断或与本轮重叠，改动记录不完整");
                return c;
            } else if (!VcsStatus.key(m.workspace).equals(c.wsKey)) {
                markBroken(m, "该任务在不同的工作副本中执行过，无法自动还原");
                return c;
            }
            c.manifest = m;
            m.state = RUNNING;
            save(m);
            synchronized (cacheLock(c.wsKey)) {
                c.vcsBefore = VcsStatus.read(c.workspace);
                m.vcs = c.vcsBefore.type;
                c.cache = cache(c);
                if (alone) {
                    c.cache.compactIfNeeded();
                }
                c.before = c.cache.scan(c.vcsBefore);
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("建立修改前快照失败 taskId={} reason={}", task.getId(), e.getMessage());
            cachesRemove(c.wsKey);
            if (c.manifest != null) {
                markBroken(c.manifest, "建立修改前快照失败：" + e.getMessage());
            }
            c.manifest = null;
        }
        return c;
    }

    /** 结束采集并保存本轮改动；可重复调用，不抛异常 */
    public void finish(Capture c) {
        if (c == null || c.finished) {
            return;
        }
        c.finished = true;
        try {
            if (c.manifest != null) {
                record(c);
            }
        } catch (Exception e) {
            log.warn("保存本轮改动快照失败 taskId={} reason={}", c.manifest.taskId, e.getMessage());
            cachesRemove(c.wsKey);
            markBroken(c.manifest, e.getMessage() == null ? "保存改动快照失败" : e.getMessage());
        } finally {
            release(c);
        }
    }

    private void record(Capture c) throws IOException {
        Manifest m = c.manifest;
        Manifest latest = load(m.taskId);
        if (latest != null && BROKEN.equals(latest.state)) {
            return;
        }
        List<Change> changes = new ArrayList<>();
        synchronized (cacheLock(c.wsKey)) {
            VcsStatus vcsAfter = VcsStatus.read(c.workspace);
            if (!vcsAfter.type.equals(c.vcsBefore.type)) {
                throw new IOException("执行期间工作副本的版本控制类型发生变化");
            }
            WorkspaceCache.Scan after = c.cache.scan(vcsAfter);
            Set<String> paths = new TreeSet<>(c.before.files.keySet());
            paths.addAll(after.files.keySet());
            Set<String> seen = new HashSet<>();
            for (String path : paths) {
                if (c.vcsBefore.isIgnored(path) || vcsAfter.isIgnored(path)) {
                    continue;
                }
                WorkspaceCache.Entry b = c.before.files.get(path);
                WorkspaceCache.Entry a = after.files.get(path);
                if ((b != null && b.hash == null) || (a != null && a.hash == null)) {
                    if (b == null || a == null || b.size != a.size || b.mtime != a.mtime) {
                        throw new IOException("改动了超过 20MB 的文件，无法自动还原：" + path);
                    }
                    continue;
                }
                String bh = b == null ? null : b.hash;
                String ah = a == null ? null : a.hash;
                if (Objects.equals(bh, ah)) {
                    continue;
                }
                if (!seen.add(VcsStatus.key(path))) {
                    throw new IOException("文件名仅大小写发生变化，无法自动还原：" + path);
                }
                Change ch = new Change();
                ch.path = path;
                ch.before = bh;
                ch.after = ah;
                ch.dirtyAfter = vcsAfter.isDirty(path);
                if (vcsAfter.tracked() && !ch.dirtyAfter && !c.vcsBefore.isDirty(path)) {
                    throw new IOException("执行期间版本库基线发生变化（可能有更新或提交）：" + path);
                }
                if (changes.size() >= MAX_CHANGES) {
                    throw new IOException("单轮改动超过 " + MAX_CHANGES + " 个文件，无法自动还原");
                }
                if (b != null) {
                    saveBlob(m.taskId, bh, c.cache.read(b));
                }
                if (a != null) {
                    saveBlob(m.taskId, ah, c.cache.read(a));
                }
                changes.add(ch);
            }
            for (String dir : after.dirs) {
                if (!c.before.dirs.contains(dir) && !c.vcsBefore.isIgnored(dir)) {
                    m.createdDirs.add(dir);
                }
            }
        }
        if (c.overlapped) {
            m.changes.addAll(changes);
            throw new IOException("执行期间有其他 AI 任务同时修改该工作副本，无法区分改动归属");
        }
        m.changes.addAll(changes);
        m.state = READY;
        m.version++;
        save(m);
        log.info("已记录本轮改动快照 taskId={} 文件数={}", m.taskId, changes.size());
    }

    /** 本次采集到的实际改动文件；记录不可用时返回 null */
    public List<String> changedPaths(Capture c) {
        if (c == null || c.manifest == null || !READY.equals(c.manifest.state)) {
            return null;
        }
        return c.manifest.changes.stream().map(ch -> ch.path.replace('\\', '/')).distinct().toList();
    }

    /** 列表中是否展示「取消修改」 */
    public boolean available(FixTask task) {
        try {
            Manifest m = load(task);
            return m != null && !CANCELLED.equals(m.state) && !netChanges(m).isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    public CancelChangesResult preview(FixTask task, Path currentWorkspace) {
        Manifest m = require(task);
        CancelChangesResult r = base(m);
        String blocked = blockedReason(m, currentWorkspace);
        if (blocked == null && busy(VcsStatus.key(m.workspace))) {
            blocked = "该工作副本正在被 AI 修改，请等执行结束后再取消";
        }
        if (blocked != null) {
            r.setMessage(blocked);
            return r;
        }
        if (RESTORED.equals(m.state)) {
            r.setAllowed(true);
            r.setMessage("文件已还原，确认后将补记任务状态");
            return r;
        }
        fill(r, plan(m));
        return r;
    }

    /** 占用工作副本执行还原及后续状态更新；期间新的 AI 执行会等待 */
    public <T> T exclusive(FixTask task, java.util.function.Supplier<T> action) {
        String key = VcsStatus.key(require(task).workspace);
        synchronized (lock) {
            if (busy(key)) {
                throw new BizException(409, "该工作副本正在被修改，请稍后再试");
            }
            restoring.add(key);
        }
        try {
            return action.get();
        } finally {
            synchronized (lock) {
                restoring.remove(key);
                lock.notifyAll();
            }
        }
    }

    /** 还原文件，必须在 exclusive 内调用。任何冲突都不改动任何文件。 */
    public CancelChangesResult restore(FixTask task, Path currentWorkspace, String token) {
        Manifest m = require(task);
        String blocked = blockedReason(m, currentWorkspace);
        if (blocked != null) {
            throw new BizException(409, blocked);
        }
        CancelChangesResult r = base(m);
        if (RESTORED.equals(m.state)) {
            r.setAllowed(true);
            return r;
        }
        if (!r.getToken().equals(token)) {
            throw new BizException(409, "该任务的改动记录已变化，请重新打开预览");
        }
        List<Plan> plans = plan(m);
        fill(r, plans);
        if (!r.isAllowed()) {
            throw new BizException(409, r.getMessage());
        }
        Path ws = Path.of(m.workspace);
        // 先删除再写入，兼容文件与目录互换
        List<Plan> ordered = new ArrayList<>(plans);
        ordered.sort(Comparator.comparing(p -> p.target() != null));
        List<Plan> done = new ArrayList<>();
        try {
            Map<String, byte[]> contents = new HashMap<>();
            for (Plan p : ordered) {
                if (p.target() != null) {
                    contents.put(p.path(), readBlob(m.taskId, p.target()));
                }
            }
            for (Plan p : ordered) {
                Path file = resolve(ws, p.path());
                if (!Objects.equals(currentHash(file), p.current())) {
                    throw new IOException("文件在还原过程中被修改：" + p.path());
                }
                done.add(p);
                apply(file, contents.get(p.path()));
            }
            m.state = RESTORED;
            save(m);
        } catch (Exception e) {
            m.state = READY;
            List<String> failed = new ArrayList<>();
            for (int i = done.size() - 1; i >= 0; i--) {
                Plan p = done.get(i);
                try {
                    Path file = resolve(ws, p.path());
                    if (!Objects.equals(currentHash(file), p.current())) {
                        apply(file, p.current() == null ? null : readBlob(m.taskId, p.current()));
                    }
                } catch (Exception ex) {
                    failed.add(p.path());
                }
            }
            log.warn("还原改动失败 taskId={} reason={} 未恢复={}", m.taskId, e.getMessage(), failed);
            throw new BizException(500, "还原失败：" + e.getMessage()
                    + (failed.isEmpty() ? "。已恢复到取消前的状态" : "。以下文件需手动检查：" + String.join("、", failed)));
        }
        m.createdDirs.stream().sorted(Comparator.comparingInt(String::length).reversed())
                .forEach(d -> removeIfEmpty(ws, d));
        return r;
    }

    public void markCancelled(FixTask task) {
        try {
            Manifest m = load(task);
            if (m != null) {
                m.state = CANCELLED;
                save(m);
            }
        } catch (IOException e) {
            log.warn("更新快照状态失败 taskId={} reason={}", task.getId(), e.getMessage());
        }
    }

    private String blockedReason(Manifest m, Path currentWorkspace) {
        if (CANCELLED.equals(m.state)) {
            return "该任务的修改已经取消";
        }
        if (BROKEN.equals(m.state)) {
            return m.reason;
        }
        if (RUNNING.equals(m.state)) {
            return busy(VcsStatus.key(m.workspace))
                    ? "该工作副本正在被 AI 修改，请等执行结束后再取消"
                    : "执行过程被中断（如后端重启），改动记录不完整，无法自动还原";
        }
        if (currentWorkspace == null || !VcsStatus.key(m.workspace)
                .equals(VcsStatus.key(currentWorkspace.toAbsolutePath().normalize().toString()))) {
            return "当前配置的工作副本与执行时不一致，执行时为：" + m.workspace;
        }
        if (!Files.isDirectory(Path.of(m.workspace))) {
            return "工作副本目录不存在：" + m.workspace;
        }
        return null;
    }

    /** 每个文件按时间顺序的改动链，去掉首尾相同且中间连续的链 */
    private Map<String, List<Change>> netChanges(Manifest m) {
        Map<String, List<Change>> chains = new TreeMap<>();
        for (Change ch : m.changes) {
            chains.computeIfAbsent(ch.path, k -> new ArrayList<>()).add(ch);
        }
        chains.values().removeIf(chain -> {
            for (int i = 1; i < chain.size(); i++) {
                if (!Objects.equals(chain.get(i - 1).after, chain.get(i).before)) {
                    return false;
                }
            }
            return Objects.equals(chain.get(0).before, chain.get(chain.size() - 1).after);
        });
        return chains;
    }

    private List<Plan> plan(Manifest m) {
        Path ws = Path.of(m.workspace);
        VcsStatus vcs;
        try {
            vcs = VcsStatus.read(ws);
        } catch (IOException e) {
            throw new BizException(500, "无法读取版本控制状态：" + e.getMessage());
        }
        if (!vcs.type.equals(m.vcs)) {
            throw new BizException(409, "工作副本的版本控制类型已变化，无法自动还原");
        }
        List<Plan> plans = new ArrayList<>();
        for (Map.Entry<String, List<Change>> me : netChanges(m).entrySet()) {
            String path = me.getKey();
            List<Change> chain = me.getValue();
            String target = chain.get(0).before;
            Change last = chain.get(chain.size() - 1);
            String current;
            String conflict = null;
            try {
                current = currentHash(resolve(ws, path));
            } catch (IOException e) {
                plans.add(new Plan(path, last.after, target, e.getMessage()));
                continue;
            }
            String expected = current;
            for (int i = chain.size() - 1; i >= 0; i--) {
                if (!Objects.equals(expected, chain.get(i).after)) {
                    conflict = "之后又被其他任务或手动修改过";
                    break;
                }
                expected = chain.get(i).before;
            }
            if (conflict == null && vcs.tracked() && last.dirtyAfter && !vcs.isDirty(path)) {
                conflict = "改动已提交到版本库";
            }
            plans.add(new Plan(path, last.after, target, conflict));
        }
        return plans;
    }

    private void fill(CancelChangesResult r, List<Plan> plans) {
        int conflicts = 0;
        for (Plan p : plans) {
            String action = p.target() == null ? "DELETE" : p.current() == null ? "RECREATE" : "RESTORE";
            r.getFiles().add(new CancelChangesResult.FileChange(p.path(), action, p.conflict()));
            if (p.conflict() != null) {
                conflicts++;
            }
        }
        r.setAllowed(!plans.isEmpty() && conflicts == 0);
        if (plans.isEmpty()) {
            r.setMessage("该任务没有需要还原的改动");
        } else if (conflicts > 0) {
            r.setMessage("有 " + conflicts + " 个文件存在冲突，为避免覆盖其他改动，本次不会还原任何文件");
        }
    }

    private CancelChangesResult base(Manifest m) {
        CancelChangesResult r = new CancelChangesResult();
        r.setTaskId(m.taskId);
        r.setWorkspace(m.workspace);
        r.setToken(m.taskId + "-" + m.version);
        return r;
    }

    private Path resolve(Path ws, String rel) throws IOException {
        Path file = ws.resolve(rel).normalize();
        if (!file.startsWith(ws) || file.equals(ws)) {
            throw new IOException("路径超出工作副本范围");
        }
        for (Path p = file; !p.equals(ws); p = p.getParent()) {
            if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
                BasicFileAttributes attrs = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attrs.isSymbolicLink() || attrs.isOther()) {
                    throw new IOException("路径包含链接，无法自动还原");
                }
                if (p.equals(file) ? !attrs.isRegularFile() : !attrs.isDirectory()) {
                    throw new IOException("文件与目录类型发生变化，无法自动还原");
                }
            }
        }
        return file;
    }

    private String currentHash(Path file) throws IOException {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (Files.size(file) > WorkspaceCache.MAX_FILE) {
            return "oversize";
        }
        return WorkspaceCache.sha256(Files.readAllBytes(file));
    }

    private void apply(Path file, byte[] bytes) throws IOException {
        if (bytes == null) {
            Files.deleteIfExists(file);
            return;
        }
        Files.createDirectories(file.getParent());
        // 原地写入以保留文件权限与属性
        Files.write(file, bytes);
    }

    private void removeIfEmpty(Path ws, String rel) {
        try {
            Path dir = ws.resolve(rel).normalize();
            if (!dir.startsWith(ws) || dir.equals(ws) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
                if (s.iterator().hasNext()) {
                    return;
                }
            }
            Files.delete(dir);
        } catch (IOException ignored) {
            // 空目录清理失败不影响结果
        }
    }

    private boolean busy(String key) {
        synchronized (lock) {
            return restoring.stream().anyMatch(k -> overlaps(k, key))
                    || active.stream().anyMatch(c -> overlaps(c.wsKey, key));
        }
    }

    private static boolean overlaps(String a, String b) {
        Path pa = Path.of(a);
        Path pb = Path.of(b);
        return pa.startsWith(pb) || pb.startsWith(pa);
    }

    private void release(Capture c) {
        synchronized (lock) {
            active.remove(c);
        }
    }

    private Object cacheLock(String key) {
        synchronized (lock) {
            return cacheLocks.computeIfAbsent(key, k -> new Object());
        }
    }

    private WorkspaceCache cache(Capture c) throws IOException {
        synchronized (lock) {
            WorkspaceCache existing = caches.get(c.wsKey);
            if (existing != null) {
                return existing;
            }
        }
        String id = WorkspaceCache.sha256(c.wsKey.getBytes(java.nio.charset.StandardCharsets.UTF_8)).substring(0, 16);
        WorkspaceCache created = new WorkspaceCache(c.workspace, root.resolve("cache").resolve(id), root, mapper);
        synchronized (lock) {
            caches.put(c.wsKey, created);
        }
        return created;
    }

    private void cachesRemove(String key) {
        synchronized (lock) {
            caches.remove(key);
        }
    }

    private Path taskDir(Long id) {
        return root.resolve("tasks").resolve(String.valueOf(id));
    }

    private Manifest load(Long id) throws IOException {
        Path f = taskDir(id).resolve("manifest.json");
        return Files.exists(f) ? mapper.readValue(f.toFile(), Manifest.class) : null;
    }

    private Manifest load(FixTask task) throws IOException {
        Manifest m = load(task.getId());
        // 任务 ID 可能在不同数据库间重复，用幂等键确认是同一个任务
        return m != null && Objects.equals(m.taskKey, task.getIdempotencyKey()) ? m : null;
    }

    private Manifest require(FixTask task) {
        try {
            Manifest m = load(task);
            if (m == null) {
                throw new BizException(404, "本机没有该任务的改动快照，无法自动还原");
            }
            return m;
        } catch (IOException e) {
            throw new BizException(500, "读取改动快照失败：" + e.getMessage());
        }
    }

    private void save(Manifest m) throws IOException {
        Path dir = taskDir(m.taskId);
        Files.createDirectories(dir);
        WorkspaceCache.writeAtomic(dir.resolve("manifest.json"), mapper.writeValueAsBytes(m));
    }

    private void markBroken(Manifest m, String reason) {
        m.state = BROKEN;
        m.reason = reason;
        try {
            save(m);
        } catch (IOException e) {
            log.warn("保存快照状态失败 taskId={} reason={}", m.taskId, e.getMessage());
        }
    }

    private void saveBlob(Long id, String hash, byte[] bytes) throws IOException {
        Path f = taskDir(id).resolve("blobs").resolve(hash);
        if (!Files.exists(f)) {
            Files.createDirectories(f.getParent());
            WorkspaceCache.writeAtomic(f, bytes);
        }
    }

    private byte[] readBlob(Long id, String hash) throws IOException {
        byte[] bytes = Files.readAllBytes(taskDir(id).resolve("blobs").resolve(hash));
        if (!WorkspaceCache.sha256(bytes).equals(hash)) {
            throw new IOException("快照文件已损坏");
        }
        return bytes;
    }
}
