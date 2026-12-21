package cn.bugflow.bug.service;

import cn.bugflow.bug.dto.RequirementQuery;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.entity.Requirement;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.bug.mapper.RequirementMapper;
import cn.bugflow.framework.common.BizException;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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
public class RequirementService {

    private final RequirementMapper requirementMapper;
    private final ProjectModuleMapper moduleMapper;
    private final ModuleAccessService moduleAccess;

    public IPage<Requirement> list(RequirementQuery q) {
        int pageNum = q.getPageNum() == null || q.getPageNum() < 1 ? 1 : q.getPageNum();
        int pageSize = q.getPageSize() == null || q.getPageSize() < 1 ? 20 : Math.min(q.getPageSize(), 200);
        List<Long> moduleIds = moduleAccess.visibleModuleIds();
        if (moduleIds.isEmpty()) {
            return new Page<>(pageNum, pageSize);
        }

        IPage<Requirement> page = requirementMapper.selectPage(new Page<>(pageNum, pageSize),
                Wrappers.<Requirement>lambdaQuery()
                        .in(Requirement::getModuleId, moduleIds)
                        .eq(q.getModuleId() != null, Requirement::getModuleId, q.getModuleId())
                        .eq(notBlank(q.getStatus()), Requirement::getStatus, q.getStatus())
                        .eq(notBlank(q.getPriority()), Requirement::getPriority, q.getPriority())
                        .like(notBlank(q.getAssignee()), Requirement::getAssignee, q.getAssignee())
                        .ge(notBlank(q.getChangedDateFrom()), Requirement::getChangedDate,
                                notBlank(q.getChangedDateFrom())
                                        ? LocalDate.parse(q.getChangedDateFrom()).atStartOfDay() : null)
                        .le(notBlank(q.getChangedDateTo()), Requirement::getChangedDate,
                                notBlank(q.getChangedDateTo())
                                        ? LocalDate.parse(q.getChangedDateTo()).atTime(LocalTime.MAX) : null)
                        .and(notBlank(q.getKeyword()), w -> w.like(Requirement::getTitle, q.getKeyword())
                                .or().like(Requirement::getDescription, q.getKeyword())
                                .or().like(Requirement::getAssignee, q.getKeyword())
                                .or().like(Requirement::getStatus, q.getKeyword())
                                .or().like(Requirement::getPriority, q.getKeyword()))
                        .orderByDesc(Requirement::getChangedDate));

        fillModuleName(page.getRecords());
        return page;
    }

    public Requirement detail(Long id) {
        Requirement requirement = requirementMapper.selectById(id);
        if (requirement == null) {
            throw new BizException(404, "需求不存在");
        }
        moduleAccess.assertAccess(requirement.getModuleId());
        fillModuleName(List.of(requirement));
        return requirement;
    }

    public Requirement create(Requirement req) {
        moduleAccess.assertAccess(req.getModuleId());
        Requirement requirement = new Requirement();
        requirement.setModuleId(req.getModuleId());
        requirement.setTitle(trimToNull(req.getTitle()));
        requirement.setDescription(trimToNull(req.getDescription()));
        requirement.setStatus(req.getStatus() == null || req.getStatus().isBlank() ? "DRAFT" : req.getStatus());
        requirement.setPriority(trimToNull(req.getPriority()));
        requirement.setAssignee(trimToNull(req.getAssignee()));
        requirement.setChangedDate(req.getChangedDate());
        requirement.setSourceSystem("manual");
        if (requirement.getTitle() == null) {
            throw new BizException(400, "需求标题不能为空");
        }
        requirementMapper.insert(requirement);
        fillModuleName(List.of(requirement));
        return requirement;
    }

    public Requirement update(Long id, Requirement req) {
        Requirement requirement = requirementMapper.selectById(id);
        if (requirement == null) {
            throw new BizException(404, "需求不存在");
        }
        moduleAccess.assertAccess(requirement.getModuleId());
        if (req.getModuleId() != null) {
            moduleAccess.assertAccess(req.getModuleId());
            requirement.setModuleId(req.getModuleId());
        }
        requirement.setTitle(trimToNull(req.getTitle()));
        requirement.setDescription(trimToNull(req.getDescription()));
        requirement.setStatus(req.getStatus());
        requirement.setPriority(trimToNull(req.getPriority()));
        requirement.setAssignee(trimToNull(req.getAssignee()));
        requirement.setChangedDate(req.getChangedDate());
        requirementMapper.updateById(requirement);
        fillModuleName(List.of(requirement));
        return requirement;
    }

    public void delete(Long id) {
        Requirement requirement = requirementMapper.selectById(id);
        if (requirement == null) {
            return;
        }
        moduleAccess.assertAccess(requirement.getModuleId());
        requirementMapper.deleteById(id);
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void fillModuleName(List<Requirement> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        List<Long> ids = rows.stream().map(Requirement::getModuleId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, ProjectModule> modules = moduleMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(ProjectModule::getId, Function.identity(), (a, b) -> a));
        rows.forEach(row -> {
            ProjectModule module = modules.get(row.getModuleId());
            if (module != null) {
                row.setModuleName(module.getName());
            }
        });
    }
}
