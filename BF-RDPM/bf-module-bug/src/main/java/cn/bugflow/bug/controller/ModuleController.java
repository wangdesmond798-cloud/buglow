package cn.bugflow.bug.controller;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import cn.bugflow.bug.dto.ProjectCard;
import cn.bugflow.bug.dto.ProjectCredential;
import cn.bugflow.bug.dto.ProjectMemberSaveRequest;
import cn.bugflow.bug.dto.ProjectMemberVO;
import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.entity.Requirement;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.bug.mapper.RequirementMapper;
import cn.bugflow.bug.service.ModuleAccessService;
import cn.bugflow.bug.service.ProjectService;
import cn.bugflow.framework.common.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/modules")
@RequiredArgsConstructor
public class ModuleController {

    private final ModuleAccessService accessService;
    private final ProjectService projectService;
    private final BugMapper bugMapper;
    private final ProjectModuleMapper moduleMapper;
    private final RequirementMapper requirementMapper;

    /** 当前用户可见的项目：admin 看全部，普通用户看所属团队及被加入为成员的项目 */
    @GetMapping
    public R<List<ProjectModule>> list() {
        return R.ok(accessService.visibleModules());
    }

    /** 项目入口页卡片：项目信息 + 缺陷/需求统计 */
    @GetMapping("/cards")
    public R<List<ProjectCard>> cards() {
        List<ProjectCard> cards = accessService.visibleModules().stream().map(module -> {
            ProjectCard card = new ProjectCard();
            card.setId(module.getId());
            card.setCode(module.getCode());
            card.setName(module.getName());
            card.setDescription(module.getDescription());
            card.setDeptId(module.getDeptId());
            card.setZentaoProductId(module.getZentaoProductId());
            card.setOwner(module.getOwner());
            Long total = bugMapper.selectCount(Wrappers.<Bug>lambdaQuery()
                    .eq(Bug::getModuleId, module.getId()));
            Long open = bugMapper.selectCount(Wrappers.<Bug>lambdaQuery()
                    .eq(Bug::getModuleId, module.getId())
                    .notIn(Bug::getFixStatus, List.of("FIXED", "IGNORED", "RESOLVED")));
            Long storyTotal = requirementMapper.selectCount(Wrappers.<Requirement>lambdaQuery()
                    .eq(Requirement::getModuleId, module.getId()));
            Long storyDone = requirementMapper.selectCount(Wrappers.<Requirement>lambdaQuery()
                    .eq(Requirement::getModuleId, module.getId())
                    .eq(Requirement::getStatus, "DONE"));
            card.setBugCount(total == null ? 0L : total);
            card.setOpenCount(open == null ? 0L : open);
            card.setRequirementCount(storyTotal == null ? 0L : storyTotal);
            card.setRequirementDoneCount(storyDone == null ? 0L : storyDone);
            return card;
        }).toList();
        return R.ok(cards);
    }

    /** 编辑项目时读取凭证（密码解密），仅管理员/项目负责人可调用 */
    @GetMapping("/{id}/credentials")
    public R<ProjectCredential> credentials(@PathVariable Long id) {
        return R.ok(projectService.credential(id));
    }

    /** 项目 Agent 说明书与默认 AI（项目成员均可见，保存仅限负责人/管理员） */
    @GetMapping("/{id}/ai-config")
    public R<Map<String, Object>> aiConfig(@PathVariable Long id) {
        accessService.assertAccess(id);
        ProjectModule module = moduleMapper.selectById(id);
        if (module == null) {
            throw new cn.bugflow.framework.common.BizException(404, "项目不存在");
        }
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("moduleId", id);
        data.put("agentInstructions", module.getAgentInstructions());
        data.put("defaultProvider", module.getDefaultProvider());
        return R.ok(data);
    }

    /** 保存项目 Agent 说明书与默认 AI，下一轮执行即刻生效 */
    @PutMapping("/{id}/ai-config")
    public R<ProjectModule> saveAiConfig(@PathVariable Long id, @RequestBody ProjectCredential req) {
        return R.ok(projectService.saveAiConfig(id, req));
    }

    /** 测试项目配置的本地代码仓库是否可连接 */
    @PostMapping("/{id}/repo/test")
    public R<Map<String, Object>> testRepoConnection(@PathVariable Long id,
                                                     @RequestBody(required = false) Map<String, Object> req) {
        return R.ok(projectService.testRepoConnection(id, req));
    }

    @GetMapping("/{id}/members")
    public R<List<ProjectMemberVO>> members(@PathVariable Long id) {
        return R.ok(projectService.members(id));
    }

    @PutMapping("/{id}/members")
    public R<List<ProjectMemberVO>> saveMembers(@PathVariable Long id,
                                                @RequestBody ProjectMemberSaveRequest req) {
        return R.ok(projectService.saveMembers(id, req));
    }

    @PostMapping
    public R<ProjectModule> create(@RequestBody ProjectModule module) {
        return R.ok(projectService.create(module));
    }

    @PutMapping("/{id}")
    public R<ProjectModule> update(@PathVariable Long id, @RequestBody ProjectModule module) {
        return R.ok(projectService.update(id, module));
    }
}
