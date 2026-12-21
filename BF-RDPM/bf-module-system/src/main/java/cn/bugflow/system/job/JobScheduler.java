package cn.bugflow.system.job;

import cn.bugflow.framework.common.BizException;
import cn.bugflow.system.entity.JobInfo;
import cn.bugflow.system.entity.JobLog;
import cn.bugflow.system.mapper.JobInfoMapper;
import cn.bugflow.system.mapper.JobLogMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/** 数据库驱动的轻量调度器：替代 WH 的 Quartz starter，支持动态增删启停与执行日志 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobScheduler implements ApplicationRunner {
    private final TaskScheduler taskScheduler;
    private final JobInfoMapper jobMapper;
    private final JobLogMapper logMapper;
    private final List<JobHandler> handlers;

    private final Map<Long, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();
    private final Map<String, JobHandler> handlerMap = new HashMap<>();

    @Override
    public void run(ApplicationArguments args) {
        handlers.forEach(handler -> handlerMap.put(handler.name(), handler));
        try {
            refreshAll();
        } catch (Exception e) {
            // 数据库尚未升级时不能阻断后端启动，页面会提示调度器未加载
            log.warn("定时任务调度器初始化失败：{}", e.getMessage());
        }
    }

    /** 按数据库当前状态重建全部调度 */
    public synchronized void refreshAll() {
        futures.values().forEach(future -> future.cancel(false));
        futures.clear();
        List<JobInfo> jobs = jobMapper.selectList(Wrappers.<JobInfo>lambdaQuery()
                .eq(JobInfo::getStatus, 1));
        jobs.forEach(this::schedule);
    }

    public synchronized void remove(Long jobId) {
        ScheduledFuture<?> future = futures.remove(jobId);
        if (future != null) {
            future.cancel(false);
        }
    }

    /** 当前可用的内置处理器名称，供前端下拉选择 */
    public List<String> supportedHandlers() {
        return new ArrayList<>(handlerMap.keySet());
    }

    /** 校验并兼容 Quartz 7 段 cron：去掉可选的年份字段，把 ? 归一为 * */
    public String validateCron(String cron) {
        String normalized = normalizeCron(cron);
        try {
            CronExpression.parse(normalized);
        } catch (Exception e) {
            throw new BizException(400, "CRON 表达式不合法：" + e.getMessage());
        }
        return normalized;
    }

    public List<LocalDateTime> nextTimes(String cron, int count) {
        CronExpression expression = CronExpression.parse(validateCron(cron));
        int size = Math.max(1, Math.min(count, 20));
        List<LocalDateTime> result = new ArrayList<>();
        LocalDateTime cursor = LocalDateTime.now();
        for (int i = 0; i < size; i++) {
            TemporalAccessor next = expression.next(cursor);
            if (next == null) {
                break;
            }
            LocalDateTime time = LocalDateTime.from(next);
            result.add(time);
            cursor = time;
        }
        return result;
    }

    /** 立即执行一次，返回执行结果文本 */
    public String trigger(Long jobId) {
        JobInfo job = jobMapper.selectById(jobId);
        if (job == null) {
            throw new BizException(404, "定时任务不存在");
        }
        return execute(job, 1);
    }

    private void schedule(JobInfo job) {
        try {
            CronExpression expression = CronExpression.parse(validateCron(job.getCronExpression()));
            Trigger trigger = context -> {
                Date last = context.lastScheduledExecutionTime();
                if (last == null) {
                    last = context.lastCompletionTime();
                }
                LocalDateTime base = last == null
                        ? LocalDateTime.now()
                        : LocalDateTime.ofInstant(last.toInstant(), ZoneId.systemDefault());
                TemporalAccessor next = expression.next(base);
                return next == null ? null : LocalDateTime.from(next).atZone(ZoneId.systemDefault()).toInstant();
            };
            ScheduledFuture<?> future = taskScheduler.schedule(() -> runScheduled(job.getId()), trigger);
            futures.put(job.getId(), future);
        } catch (Exception e) {
            log.warn("任务[{}]调度失败：{}", job.getName(), e.getMessage());
        }
    }

    private void runScheduled(Long jobId) {
        try {
            JobInfo job = jobMapper.selectById(jobId);
            if (job == null || !Integer.valueOf(1).equals(job.getStatus())) {
                remove(jobId);
                return;
            }
            execute(job, 1);
        } catch (Exception e) {
            log.warn("定时任务[{}]执行失败：{}", jobId, e.getMessage());
        }
    }

    private String execute(JobInfo job, int executeIndex) {
        JobLog logRow = new JobLog();
        logRow.setJobId(job.getId());
        logRow.setHandlerName(job.getHandlerName());
        logRow.setHandlerParam(job.getHandlerParam());
        logRow.setExecuteIndex(executeIndex);
        logRow.setBeginTime(LocalDateTime.now());
        logRow.setStatus(1);
        logMapper.insert(logRow);

        String result = "";
        int retry = Math.max(0, job.getRetryCount() == null ? 0 : job.getRetryCount());
        long interval = Math.max(0, job.getRetryInterval() == null ? 0 : job.getRetryInterval());
        for (int attempt = 0; attempt <= retry; attempt++) {
            try {
                JobHandler handler = handlerMap.get(job.getHandlerName());
                if (handler == null) {
                    throw new BizException(404, "未找到处理器：" + job.getHandlerName());
                }
                result = handler.execute(job.getHandlerParam());
                logRow.setStatus(1);
                break;
            } catch (Exception e) {
                logRow.setStatus(0);
                result = stackTrace(e);
                if (attempt < retry && interval > 0) {
                    try {
                        Thread.sleep(interval);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }

        logRow.setResult(truncate(result));
        logRow.setEndTime(LocalDateTime.now());
        if (logRow.getBeginTime() != null) {
            logRow.setDuration((int) Duration.between(logRow.getBeginTime(), logRow.getEndTime()).toMillis());
        }
        logMapper.updateById(logRow);
        return result == null ? "" : result;
    }

    private String normalizeCron(String cron) {
        if (cron == null || cron.isBlank()) {
            throw new BizException(400, "CRON 表达式不能为空");
        }
        String value = cron.trim();
        String[] parts = value.split("\\s+");
        if (parts.length == 7) {
            value = String.join(" ", Arrays.copyOf(parts, 6));
        }
        return value.replace("?", "*");
    }

    private String stackTrace(Exception e) {
        StringBuilder builder = new StringBuilder(e.getClass().getSimpleName()).append(": ").append(e.getMessage());
        StackTraceElement[] elements = e.getStackTrace();
        for (int i = 0; i < Math.min(8, elements.length); i++) {
            builder.append("\n\tat ").append(elements[i]);
        }
        return builder.toString();
    }

    private String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > 4000 ? value.substring(0, 4000) : value;
    }

    @PreDestroy
    public void shutdown() {
        futures.values().forEach(future -> future.cancel(false));
        futures.clear();
    }
}
