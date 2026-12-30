package cn.bugflow.task.service;

import cn.bugflow.framework.common.BizException;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 同一工作副本（含互相嵌套的目录）按先来后到串行执行，不同目录互不影响。
 * 一键修复、返工、批量修复、派单和对话追问共用这一条队列。
 */
@Component
public class WorkspaceQueue {

    private final Object monitor = new Object();
    private final List<Ticket> running = new ArrayList<>();
    private final Deque<Ticket> waiting = new ArrayDeque<>();
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "bugflow-fix-worker");
        t.setDaemon(true);
        return t;
    });

    public final class Ticket {
        private final String key;
        private boolean released;

        private Ticket(String key) {
            this.key = key;
        }

        /** 前面还有几个占用同一目录的任务 */
        public int ahead() {
            synchronized (monitor) {
                int n = (int) running.stream().filter(t -> t != this && overlaps(t.key, key)).count();
                for (Ticket t : waiting) {
                    if (t == this) {
                        break;
                    }
                    if (overlaps(t.key, key)) {
                        n++;
                    }
                }
                return n;
            }
        }

        public void await() {
            synchronized (monitor) {
                while (!canStart(this)) {
                    try {
                        monitor.wait();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        release();
                        throw new BizException("等待工作副本空闲时被中断");
                    }
                }
                waiting.remove(this);
                running.add(this);
                monitor.notifyAll();
            }
        }

        public void release() {
            synchronized (monitor) {
                if (released) {
                    return;
                }
                released = true;
                waiting.remove(this);
                running.remove(this);
                monitor.notifyAll();
            }
        }
    }

    /** 立即占位，保证后台线程的执行顺序与提交顺序一致 */
    public Ticket reserve(String workspace) {
        Ticket t = new Ticket(key(workspace));
        synchronized (monitor) {
            waiting.add(t);
        }
        return t;
    }

    public void submit(Runnable job) {
        pool.execute(job);
    }

    public Ticket acquire(String workspace) {
        Ticket t = reserve(workspace);
        t.await();
        return t;
    }

    /** 目录空闲时立即占用，否则返回 null */
    public Ticket tryAcquire(String workspace) {
        Ticket t = new Ticket(key(workspace));
        synchronized (monitor) {
            if (running.stream().anyMatch(o -> overlaps(o.key, t.key))
                    || waiting.stream().anyMatch(o -> overlaps(o.key, t.key))) {
                return null;
            }
            running.add(t);
            return t;
        }
    }

    private boolean canStart(Ticket t) {
        return t.ahead() == 0;
    }

    static String key(String workspace) {
        String k = Path.of(workspace).toAbsolutePath().normalize().toString().replace('\\', '/');
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            k = k.toLowerCase(Locale.ROOT);
        }
        return k.endsWith("/") ? k : k + "/";
    }

    private static boolean overlaps(String a, String b) {
        return a.startsWith(b) || b.startsWith(a);
    }
}
