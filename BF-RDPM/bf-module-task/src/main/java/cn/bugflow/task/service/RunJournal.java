package cn.bugflow.task.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * 本机正在执行的任务、批次与派单计划清单，只保存在本机磁盘。
 * 每个后端进程持有自己清单的文件锁；锁已释放的清单属于本机上已经退出的进程。
 */
@Slf4j
@Component
public class RunJournal {

    public static final String TASK = "TASK";
    public static final String BATCH = "BATCH";
    public static final String PLAN = "PLAN";

    /** key 用于确认数据库中的记录仍是同一条，避免换库后误伤同号记录 */
    public record Entry(String type, Long id, String key) { }

    private final Path dir;
    private final String self = UUID.randomUUID().toString();
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<Entry> entries = new ArrayList<>();
    private FileChannel channel;
    private FileLock lock;

    public RunJournal(@Value("${ai.cursor.journal-dir:${user.home}/.bugflow/run-journal}") String dir) {
        this.dir = Path.of(dir).toAbsolutePath().normalize();
    }

    public synchronized void add(String type, Long id, String key) {
        entries.removeIf(e -> e.type().equals(type) && e.id().equals(id));
        entries.add(new Entry(type, id, key));
        flush();
    }

    public synchronized void remove(String type, Long id) {
        if (entries.removeIf(e -> e.type().equals(type) && e.id().equals(id))) {
            flush();
        }
    }

    /** 处理已退出进程留下的记录；handler 返回 false 的记录留到下次启动再试 */
    public synchronized void recover(Predicate<Entry> handler) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".json")).toList();
        } catch (IOException e) {
            log.warn("读取本机执行清单失败：{}", e.getMessage());
            return;
        }
        for (Path file : files) {
            String name = file.getFileName().toString().replace(".json", "");
            if (name.equals(self)) {
                continue;
            }
            Path lockFile = dir.resolve(name + ".lock");
            boolean done = false;
            try (FileChannel ch = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                FileLock l = ch.tryLock();
                if (l == null) {
                    continue;
                }
                List<Entry> left = new ArrayList<>();
                for (Entry e : mapper.readValue(file.toFile(), Entry[].class)) {
                    if (!handler.test(e)) {
                        left.add(e);
                    }
                }
                if (left.isEmpty()) {
                    Files.deleteIfExists(file);
                    done = true;
                } else {
                    write(file, left);
                }
                l.release();
            } catch (Exception e) {
                log.warn("回收本机执行清单失败 {}：{}", file, e.getMessage());
            }
            if (done) {
                try {
                    Files.deleteIfExists(lockFile);
                } catch (IOException ignored) {
                    // 残留的锁文件不影响使用
                }
            }
        }
    }

    private void flush() {
        try {
            Path file = dir.resolve(self + ".json");
            if (entries.isEmpty()) {
                close();
                Files.deleteIfExists(file);
                Files.deleteIfExists(dir.resolve(self + ".lock"));
                return;
            }
            if (lock == null) {
                Files.createDirectories(dir);
                channel = FileChannel.open(dir.resolve(self + ".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                lock = channel.lock();
            }
            write(file, entries);
        } catch (Exception e) {
            log.warn("写入本机执行清单失败：{}", e.getMessage());
        }
    }

    synchronized void close() throws IOException {
        if (channel != null) {
            channel.close();
            channel = null;
            lock = null;
        }
    }

    private void write(Path file, List<Entry> list) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        mapper.writeValue(tmp.toFile(), list);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
