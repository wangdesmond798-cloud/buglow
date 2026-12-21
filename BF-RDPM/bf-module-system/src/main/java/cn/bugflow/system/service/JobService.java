package cn.bugflow.system.service;

import cn.bugflow.framework.auth.LoginUser;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.system.dto.JobLogQuery;
import cn.bugflow.system.dto.JobQuery;
import cn.bugflow.system.dto.JobSaveRequest;
import cn.bugflow.system.entity.JobInfo;
import cn.bugflow.system.entity.JobLog;
import cn.bugflow.system.job.JobScheduler;
import cn.bugflow.system.mapper.JobInfoMapper;
import cn.bugflow.system.mapper.JobLogMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class JobService {
    private final JobInfoMapper jobMapper;
    private final JobLogMapper logMapper;
    private final JobScheduler scheduler;

    public IPage<JobInfo> pageJobs(JobQuery q) {
        LambdaQueryWrapper<JobInfo> w = Wrappers.<JobInfo>lambdaQuery();
        if (q.getStatus() != null) {
            w.eq(JobInfo::getStatus, q.getStatus());
        }
        if (StringUtils.hasText(q.getHandlerName())) {
            w.eq(JobInfo::getHandlerName, q.getHandlerName().trim());
        }
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            w.and(x -> x.like(JobInfo::getName, kw)
                    .or().like(JobInfo::getHandlerName, kw)
                    .or().like(JobInfo::getHandlerParam, kw)
                    .or().like(JobInfo::getCronExpression, kw));
        }
        w.orderByDesc(JobInfo::getId);
        return jobMapper.selectPage(new Page<>(q.getPageNum(), q.getPageSize()), w);
    }

    @Transactional(rollbackFor = Exception.class)
    public JobInfo save(JobSaveRequest req) {
        requireAdmin();
        if (!StringUtils.hasText(req.getName()) || !StringUtils.hasText(req.getHandlerName())
                || !StringUtils.hasText(req.getCronExpression())) {
            throw new BizException(400, "任务名称、处理器与 CRON 表达式必填");
        }
        scheduler.validateCron(req.getCronExpression());
        JobInfo job = req.getId() == null ? new JobInfo() : jobMapper.selectById(req.getId());
        if (job == null) {
            throw new BizException(404, "定时任务不存在");
        }
        job.setName(req.getName().trim());
        job.setHandlerName(req.getHandlerName().trim());
        job.setHandlerParam(req.getHandlerParam());
        job.setCronExpression(req.getCronExpression().trim());
        job.setRetryCount(req.getRetryCount() == null ? 0 : Math.max(0, req.getRetryCount()));
        job.setRetryInterval(req.getRetryInterval() == null ? 0 : Math.max(0, req.getRetryInterval()));
        job.setMonitorTimeout(req.getMonitorTimeout());
        if (req.getId() == null) {
            job.setStatus(1);
            job.setCreatedAt(LocalDateTime.now());
            jobMapper.insert(job);
        } else {
            job.setUpdatedAt(LocalDateTime.now());
            jobMapper.updateById(job);
        }
        scheduler.refreshAll();
        return job;
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        requireAdmin();
        jobMapper.deleteById(id);
        logMapper.delete(Wrappers.<JobLog>lambdaQuery().eq(JobLog::getJobId, id));
        scheduler.remove(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long id, Integer status) {
        requireAdmin();
        JobInfo job = jobMapper.selectById(id);
        if (job == null) {
            throw new BizException(404, "定时任务不存在");
        }
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(400, "状态只能是 1 正常或 0 暂停");
        }
        job.setStatus(status);
        job.setUpdatedAt(LocalDateTime.now());
        jobMapper.updateById(job);
        scheduler.refreshAll();
    }

    public String trigger(Long id) {
        requireAdmin();
        return scheduler.trigger(id);
    }

    public List<LocalDateTime> nextTimes(Long id, int count) {
        JobInfo job = jobMapper.selectById(id);
        if (job == null) {
            throw new BizException(404, "定时任务不存在");
        }
        return scheduler.nextTimes(job.getCronExpression(), count);
    }

    public List<String> supportedHandlers() {
        return scheduler.supportedHandlers();
    }

    public void syncScheduler() {
        requireAdmin();
        scheduler.refreshAll();
    }

    public IPage<JobLog> pageLogs(JobLogQuery q) {
        LambdaQueryWrapper<JobLog> w = Wrappers.<JobLog>lambdaQuery();
        if (q.getJobId() != null) {
            w.eq(JobLog::getJobId, q.getJobId());
        }
        if (q.getStatus() != null) {
            w.eq(JobLog::getStatus, q.getStatus());
        }
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            w.and(x -> x.like(JobLog::getHandlerName, kw)
                    .or().like(JobLog::getHandlerParam, kw)
                    .or().like(JobLog::getResult, kw));
        }
        w.orderByDesc(JobLog::getId);
        return logMapper.selectPage(new Page<>(q.getPageNum(), q.getPageSize()), w);
    }

    private void requireAdmin() {
        LoginUser user = UserContext.get();
        if (user == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        if (!"admin".equals(user.getRole())) {
            throw new BizException(403, "需要管理员权限");
        }
    }
}
