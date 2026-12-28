package cn.bugflow.bug.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.bug.dto.BugQuery;
import cn.bugflow.bug.dto.BugStats;
import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BugService {

    private final BugMapper bugMapper;
    private final ProjectModuleMapper moduleMapper;
    private final ModuleAccessService moduleAccess;

    public IPage<Bug> list(BugQuery q) {
        int pageNum = q.getPageNum() == null || q.getPageNum() < 1 ? 1 : q.getPageNum();
        int pageSize = q.getPageSize() == null || q.getPageSize() < 1 ? 20 : Math.min(q.getPageSize(), 200);
        List<Long> moduleIds = moduleAccess.visibleModuleIds();
        if (moduleIds.isEmpty()) {
            return new Page<>(pageNum, pageSize);
        }

        IPage<Bug> page = bugMapper.selectPage(new Page<>(pageNum, pageSize), buildQuery(q, moduleIds));
        fillModuleName(page.getRecords());
        return page;
    }

    /** 列表顶部统计：禅道双维度，与当前筛选条件保持一致；两维度独立，数字可重叠 */
    public BugStats stats(BugQuery q) {
        BugStats stats = new BugStats();
        List<Long> moduleIds = moduleAccess.visibleModuleIds();
        if (moduleIds.isEmpty()) {
            return stats;
        }
        stats.setResolved(countByField(q, moduleIds, Bug::getResolveStatus, "SOLVED"));
        stats.setUnresolved(countByField(q, moduleIds, Bug::getResolveStatus, "UNSOLVED"));
        stats.setConfirmed(countByField(q, moduleIds, Bug::getConfirmStatus, "CONFIRMED"));
        stats.setUnconfirmed(countByField(q, moduleIds, Bug::getConfirmStatus, "UNCONFIRMED"));
        stats.setTotal(nullToZero(bugMapper.selectCount(buildQuery(q, moduleIds))));
        return stats;
    }

    public void markResolved(Long id) {
        Bug bug = bugMapper.selectById(id);
        if (bug == null) {
            throw new BizException(404, "缺陷不存在");
        }
        moduleAccess.assertAccess(bug.getModuleId());
        if (!"FIXED".equals(bug.getFixStatus())) {
            bug.setFixStatus("RESOLVED");
            bugMapper.updateById(bug);
        }
    }

    /** 按某字段统计指定值；忽略状态维度筛选，保证四张卡数字稳定 */
    private long countByField(BugQuery q, List<Long> moduleIds,
                              com.baomidou.mybatisplus.core.toolkit.support.SFunction<Bug, ?> field,
                              String value) {
        BugQuery statQuery = withoutStatusFilter(q);
        return nullToZero(bugMapper.selectCount(
                buildQuery(statQuery, moduleIds).eq(field, value)));
    }

    /** 复制查询条件但清空所有状态维度筛选（统计卡按项目/严重度/日期/关键词等条件统计，状态维度自身不参与） */
    private BugQuery withoutStatusFilter(BugQuery q) {
        BugQuery copy = new BugQuery();
        copy.setModuleId(q.getModuleId());
        copy.setSeverity(q.getSeverity());
        copy.setPriority(q.getPriority());
        copy.setAssignee(q.getAssignee());
        copy.setKeyword(q.getKeyword());
        copy.setChangedDateFrom(q.getChangedDateFrom());
        copy.setChangedDateTo(q.getChangedDateTo());
        return copy;
    }

    private long nullToZero(Long value) {
        return value == null ? 0L : value;
    }

    private com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Bug> buildQuery(
            BugQuery q, List<Long> moduleIds) {
        return Wrappers.<Bug>lambdaQuery()
                .in(Bug::getModuleId, moduleIds)
                .eq(q.getModuleId() != null, Bug::getModuleId, q.getModuleId())
                .eq(q.getFixStatus() != null && !q.getFixStatus().isBlank()
                                && !"UNRESOLVED".equals(q.getFixStatus()),
                        Bug::getFixStatus, q.getFixStatus())
                .and("UNRESOLVED".equals(q.getFixStatus()), w -> w.isNull(Bug::getFixStatus)
                        .or().in(Bug::getFixStatus,
                                List.of("PENDING", "ASSIGNED", "FIXING", "FAILED", "IGNORED",
                                        "LOCAL_FIXED", "AI_RESOLVED")))
                .eq(q.getSeverity() != null && !q.getSeverity().isBlank(), Bug::getSeverity, q.getSeverity())
                .eq(q.getSourceStatus() != null && !q.getSourceStatus().isBlank(), Bug::getSourceStatus, q.getSourceStatus())
                .eq(q.getResolveStatus() != null && !q.getResolveStatus().isBlank(), Bug::getResolveStatus, q.getResolveStatus())
                .eq(q.getConfirmStatus() != null && !q.getConfirmStatus().isBlank(), Bug::getConfirmStatus, q.getConfirmStatus())
                .eq(q.getPriority() != null && !q.getPriority().isBlank(), Bug::getPriority, q.getPriority())
                .like(q.getAssignee() != null && !q.getAssignee().isBlank(), Bug::getAssignee, q.getAssignee())
                .ge(q.getChangedDateFrom() != null && !q.getChangedDateFrom().isBlank(),
                        Bug::getChangedDate, q.getChangedDateFrom() != null && !q.getChangedDateFrom().isBlank()
                                ? LocalDate.parse(q.getChangedDateFrom()).atStartOfDay() : null)
                .le(q.getChangedDateTo() != null && !q.getChangedDateTo().isBlank(),
                        Bug::getChangedDate, q.getChangedDateTo() != null && !q.getChangedDateTo().isBlank()
                                ? LocalDate.parse(q.getChangedDateTo()).atTime(LocalTime.MAX) : null)
                .and(q.getKeyword() != null && !q.getKeyword().isBlank(),
                        w -> {
                            w.like(Bug::getTitle, q.getKeyword())
                                    .or().like(Bug::getSteps, q.getKeyword())
                                    .or().like(Bug::getAssignee, q.getKeyword())
                                    .or().like(Bug::getSeverity, q.getKeyword())
                                    .or().like(Bug::getPriority, q.getKeyword())
                                    .or().like(Bug::getFixStatus, q.getKeyword());
                            // 支持按禅道 bugId（列表编号）精确搜索
                            Long sourceBugId = parseLong(q.getKeyword());
                            if (sourceBugId != null) {
                                w.or().eq(Bug::getSourceBugId, sourceBugId);
                            }
                        })
                .orderByDesc(Bug::getChangedDate);
    }

    public Bug detail(Long id) {
        Bug bug = bugMapper.selectById(id);
        if (bug == null) {
            throw new BizException(404, "缺陷不存在");
        }
        moduleAccess.assertAccess(bug.getModuleId());
        fillModuleName(List.of(bug));
        return bug;
    }

    /** 标记本地 AI 已解决：仅更新本地状态，绝不回写禅道 */
    public void markLocalAiResolved(Long id) {
        Bug bug = bugMapper.selectById(id);
        if (bug == null) {
            throw new BizException(404, "缺陷不存在");
        }
        moduleAccess.assertAccess(bug.getModuleId());
        bug.setFixStatus("AI_RESOLVED");
        bugMapper.updateById(bug);
    }

    public void markIgnored(Long id) {
        Bug bug = bugMapper.selectById(id);
        if (bug == null) {
            throw new BizException(404, "缺陷不存在");
        }
        moduleAccess.assertAccess(bug.getModuleId());
        bug.setFixStatus("IGNORED");
        bugMapper.updateById(bug);
    }

    /** 关键字为纯数字时解析为禅道 bugId，否则返回 null */
    private static Long parseLong(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || !trimmed.chars().allMatch(Character::isDigit)) {
            return null;
        }
        try {
            return Long.valueOf(trimmed);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void fillModuleName(List<Bug> bugs) {
        if (bugs == null || bugs.isEmpty()) {
            return;
        }
        List<Long> ids = bugs.stream().map(Bug::getModuleId).filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, ProjectModule> modules = moduleMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(ProjectModule::getId, Function.identity(), (a, b) -> a));
        bugs.forEach(b -> {
            ProjectModule m = modules.get(b.getModuleId());
            if (m != null) {
                b.setModuleName(m.getName());
            }
        });
    }
}
