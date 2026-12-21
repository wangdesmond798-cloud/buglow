package cn.bugflow.system.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.system.dto.JobLogQuery;
import cn.bugflow.system.dto.JobQuery;
import cn.bugflow.system.dto.JobSaveRequest;
import cn.bugflow.system.entity.JobInfo;
import cn.bugflow.system.entity.JobLog;
import cn.bugflow.system.service.JobService;
import com.baomidou.mybatisplus.core.metadata.IPage;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/jobs")
@RequiredArgsConstructor
public class JobController {
    private final JobService jobService;

    @GetMapping("/handlers")
    public R<List<String>> handlers() {
        return R.ok(jobService.supportedHandlers());
    }

    @GetMapping("/logs")
    public R<IPage<JobLog>> logs(JobLogQuery q) {
        return R.ok(jobService.pageLogs(q));
    }

    @GetMapping
    public R<IPage<JobInfo>> page(JobQuery q) {
        return R.ok(jobService.pageJobs(q));
    }

    @PostMapping
    public R<JobInfo> create(@RequestBody JobSaveRequest req) {
        req.setId(null);
        return R.ok(jobService.save(req));
    }

    @PutMapping("/{id}")
    public R<JobInfo> update(@PathVariable Long id, @RequestBody JobSaveRequest req) {
        req.setId(id);
        return R.ok(jobService.save(req));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        jobService.delete(id);
        return R.ok();
    }

    @PutMapping("/{id}/status")
    public R<Void> updateStatus(@PathVariable Long id, @RequestParam Integer status) {
        jobService.updateStatus(id, status);
        return R.ok();
    }

    @PutMapping("/{id}/trigger")
    public R<String> trigger(@PathVariable Long id) {
        return R.ok(jobService.trigger(id));
    }

    @GetMapping("/{id}/next-times")
    public R<List<LocalDateTime>> nextTimes(@PathVariable Long id, @RequestParam(defaultValue = "5") int count) {
        return R.ok(jobService.nextTimes(id, count));
    }

    @PostMapping("/sync")
    public R<Void> sync() {
        jobService.syncScheduler();
        return R.ok();
    }
}
