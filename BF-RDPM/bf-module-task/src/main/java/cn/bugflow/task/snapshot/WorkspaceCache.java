package cn.bugflow.task.snapshot;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

/**
 * 工作副本内容的本机增量缓存：内容追加写入 pack 文件，按大小与修改时间增量刷新。
 * 追加写保证同一轮执行期间，执行前的内容始终可读。非线程安全，由调用方加锁。
 */
final class WorkspaceCache {

    static final long MAX_FILE = 20L * 1024 * 1024;
    private static final long MAX_TOTAL = 2L * 1024 * 1024 * 1024;
    private static final long COMPACT_THRESHOLD = 200L * 1024 * 1024;
    private static final Set<String> EXCLUDED_DIRS = Set.of(
            ".git", ".svn", ".hg", "node_modules", "target", "dist", ".idea", ".vscode",
            ".gradle", "__pycache__", ".pnpm-store", ".pytest_cache", ".mypy_cache");

    public static class Entry {
        public long size;
        public long mtime;
        /** 超过大小上限的文件不缓存内容，hash 为 null */
        public String hash;
        public long offset;
        /** 扫描时刚被修改过，下次必须重新读取 */
        public boolean racy;
    }

    static final class Scan {
        final Map<String, Entry> files = new HashMap<>();
        final Set<String> dirs = new HashSet<>();
    }

    private final Path workspace;
    private final Path pack;
    private final Path index;
    private final Path excludedRoot;
    private final ObjectMapper mapper;
    private Map<String, Entry> cached;

    WorkspaceCache(Path workspace, Path dir, Path excludedRoot, ObjectMapper mapper) throws IOException {
        this.workspace = workspace;
        this.pack = dir.resolve("pack.bin");
        this.index = dir.resolve("index.json");
        this.excludedRoot = excludedRoot;
        this.mapper = mapper;
        Files.createDirectories(dir);
        cached = new HashMap<>();
        if (Files.exists(index) && Files.exists(pack)) {
            try {
                Map<String, Entry> loaded = mapper.readValue(index.toFile(), new TypeReference<HashMap<String, Entry>>() { });
                long len = Files.size(pack);
                boolean valid = loaded.values().stream().allMatch(e -> e.hash == null || e.offset + e.size <= len);
                if (valid) {
                    cached = loaded;
                }
            } catch (IOException ignored) {
                // 索引损坏时重建缓存
            }
        }
    }

    Scan scan(VcsStatus vcs) throws IOException {
        Scan scan = new Scan();
        long now = System.currentTimeMillis();
        long[] total = {0};
        try (FileChannel out = FileChannel.open(pack, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            out.position(out.size());
            Files.walkFileTree(workspace, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (dir.equals(workspace)) {
                        return FileVisitResult.CONTINUE;
                    }
                    String rel = rel(workspace, dir);
                    if (attrs.isOther() || attrs.isSymbolicLink() || dir.equals(excludedRoot)
                            || EXCLUDED_DIRS.contains(dir.getFileName().toString()) || vcs.isIgnoredSelf(rel)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    scan.dirs.add(rel);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (!attrs.isRegularFile()) {
                        return FileVisitResult.CONTINUE;
                    }
                    String rel = rel(workspace, file);
                    if (vcs.isIgnoredSelf(rel) || ".git".equals(file.getFileName().toString())) {
                        return FileVisitResult.CONTINUE;
                    }
                    long mtime = attrs.lastModifiedTime().toMillis();
                    Entry old = cached.get(rel);
                    Entry e;
                    if (old != null && !old.racy && old.size == attrs.size() && old.mtime == mtime) {
                        e = old;
                    } else {
                        e = new Entry();
                        e.size = attrs.size();
                        e.mtime = mtime;
                        e.racy = mtime > now - 3000;
                        if (e.size <= MAX_FILE) {
                            byte[] bytes = Files.readAllBytes(file);
                            e.size = bytes.length;
                            e.hash = sha256(bytes);
                            if (old != null && e.hash.equals(old.hash)) {
                                e.offset = old.offset;
                            } else {
                                e.offset = out.position();
                                writeFully(out, bytes);
                            }
                        }
                    }
                    if (e.hash != null) {
                        total[0] += e.size;
                        if (total[0] > MAX_TOTAL) {
                            throw new IOException("工作副本文件总量超过 2GB，无法建立快照");
                        }
                    }
                    scan.files.put(rel, e);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        cached = scan.files;
        saveIndex();
        return scan;
    }

    byte[] read(Entry e) throws IOException {
        try (FileChannel in = FileChannel.open(pack, StandardOpenOption.READ)) {
            ByteBuffer buf = ByteBuffer.allocate((int) e.size);
            while (buf.hasRemaining()) {
                if (in.read(buf, e.offset + buf.position()) < 0) {
                    throw new IOException("快照缓存不完整");
                }
            }
            byte[] bytes = buf.array();
            if (!sha256(bytes).equals(e.hash)) {
                throw new IOException("快照缓存校验失败");
            }
            return bytes;
        }
    }

    /** 回收 pack 中不再使用的内容；只能在没有进行中的采集时调用 */
    void compactIfNeeded() throws IOException {
        if (!Files.exists(pack)) {
            return;
        }
        long live = cached.values().stream().filter(e -> e.hash != null).mapToLong(e -> e.size).sum();
        if (Files.size(pack) - live < COMPACT_THRESHOLD) {
            return;
        }
        Path tmp = pack.resolveSibling("pack.tmp");
        Map<String, Entry> next = new HashMap<>();
        try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            for (Map.Entry<String, Entry> me : cached.entrySet()) {
                Entry e = me.getValue();
                Entry n = new Entry();
                n.size = e.size;
                n.mtime = e.mtime;
                n.hash = e.hash;
                n.racy = e.racy;
                if (e.hash != null) {
                    n.offset = out.position();
                    writeFully(out, read(e));
                }
                next.put(me.getKey(), n);
            }
        }
        Files.deleteIfExists(index);
        cached = new HashMap<>();
        Files.move(tmp, pack, StandardCopyOption.REPLACE_EXISTING);
        cached = next;
        saveIndex();
    }

    private void saveIndex() throws IOException {
        writeAtomic(index, mapper.writeValueAsBytes(cached));
    }

    private static void writeFully(FileChannel out, byte[] bytes) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        while (buf.hasRemaining()) {
            out.write(buf);
        }
    }

    static String rel(Path root, Path p) {
        return root.relativize(p).toString().replace('\\', '/');
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static void writeAtomic(Path target, byte[] bytes) throws IOException {
        Path tmp = Files.createTempFile(target.getParent(), ".bf-", ".tmp");
        try {
            Files.write(tmp, bytes);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
