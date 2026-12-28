package cn.bugflow.task.controller;

import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import cn.bugflow.framework.auth.LoginUser;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.framework.common.R;
import cn.bugflow.task.service.WorkspaceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 本机工作副本信息接口。
 * 架构：每人各自在本机运行后端与 Cursor，仅数据库在服务器共享。
 * 本机目录来自当前后端的 BUGFLOW_LOCAL_PATH 配置或项目默认目录，不写入共享数据库。
 */
@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
public class AgentController {

    private final WorkspaceService workspaceService;
    private final ProjectModuleMapper moduleMapper;

    /** 当前本机后端实际使用的代码目录（只读，供前端展示，不写共享库） */
    @GetMapping("/local-workspace")
    public R<Map<String, Object>> localWorkspace(@RequestParam(required = false) Long moduleId) {
        if (UserContext.get() == null) {
            throw new BizException(401, "未登录");
        }
        String projectPath = null;
        if (moduleId != null) {
            ProjectModule module = moduleMapper.selectById(moduleId);
            projectPath = module == null ? null : module.getLocalPath();
        }
        return R.ok(workspaceService.localInfo(projectPath));
    }
}
