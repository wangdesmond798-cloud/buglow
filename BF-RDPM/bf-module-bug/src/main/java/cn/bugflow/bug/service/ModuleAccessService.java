package cn.bugflow.bug.service;

import cn.bugflow.bug.entity.ProjectMember;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.mapper.ProjectMemberMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.framework.auth.LoginUser;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 项目可见范围：admin 看全部；普通用户看所属团队的项目，以及被加入为成员的项目。
 */
@Service
@RequiredArgsConstructor
public class ModuleAccessService {

    private final ProjectModuleMapper moduleMapper;
    private final ProjectMemberMapper memberMapper;

    public List<Long> memberProjectIds(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return memberMapper.selectList(Wrappers.<ProjectMember>lambdaQuery()
                        .select(ProjectMember::getProjectId)
                        .eq(ProjectMember::getUserId, userId))
                .stream().map(ProjectMember::getProjectId).distinct().toList();
    }

    public List<ProjectModule> visibleModules() {
        LoginUser user = UserContext.get();
        if (user == null) {
            return List.of();
        }
        LambdaQueryWrapper<ProjectModule> query = Wrappers.<ProjectModule>lambdaQuery()
                .eq(ProjectModule::getEnabled, 1);
        if ("admin".equals(user.getRole())) {
            return moduleMapper.selectList(query.orderByAsc(ProjectModule::getId));
        }
        List<Long> memberIds = memberProjectIds(user.getId());
        if (user.getDeptId() == null && memberIds.isEmpty()) {
            return List.of();
        }
        query.and(w -> {
            if (user.getDeptId() != null) {
                w.eq(ProjectModule::getDeptId, user.getDeptId());
            }
            if (!memberIds.isEmpty()) {
                if (user.getDeptId() != null) {
                    w.or();
                }
                w.in(ProjectModule::getId, memberIds);
            }
        });
        return moduleMapper.selectList(query.orderByAsc(ProjectModule::getId));
    }

    public List<Long> visibleModuleIds() {
        return visibleModules().stream().map(ProjectModule::getId).toList();
    }

    public boolean canAccess(Long moduleId) {
        if (moduleId == null) {
            return false;
        }
        return visibleModuleIds().contains(moduleId);
    }

    public void assertAccess(Long moduleId) {
        if (!canAccess(moduleId)) {
            throw new BizException(403, "无权访问该项目");
        }
    }
}
