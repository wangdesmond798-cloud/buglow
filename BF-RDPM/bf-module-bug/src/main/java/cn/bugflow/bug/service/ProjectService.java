package cn.bugflow.bug.service;

import cn.bugflow.bug.dto.ProjectCredential;
import cn.bugflow.bug.dto.ProjectMemberSaveRequest;
import cn.bugflow.bug.dto.ProjectMemberVO;
import cn.bugflow.bug.entity.ProjectMember;
import cn.bugflow.bug.entity.ProjectModule;
import cn.bugflow.framework.auth.LoginUser;
import cn.bugflow.framework.auth.SysUser;
import cn.bugflow.framework.auth.SysUserMapper;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.bug.mapper.ProjectMemberMapper;
import cn.bugflow.bug.mapper.ProjectModuleMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 项目维护：管理员与项目负责人可新增/编辑项目、维护项目凭证与成员。
 * 负责人只能维护自己负责的项目。
 */
@Service
@RequiredArgsConstructor
public class ProjectService {

    private final ProjectModuleMapper moduleMapper;
    private final ProjectMemberMapper memberMapper;
    private final SysUserMapper userMapper;
    private final CredentialCrypto credentialCrypto;
    private final ModuleAccessService accessService;

    public boolean canManage() {
        LoginUser me = UserContext.get();
        return me != null && ("admin".equals(me.getRole()) || "manager".equals(me.getRole()));
    }

    public void assertCanManage(Long moduleId) {
        if (!canManage()) {
            throw new BizException(403, "只有管理员或项目负责人可以维护项目");
        }
        ProjectModule module = moduleMapper.selectById(moduleId);
        if (module == null) {
            throw new BizException(404, "项目不存在");
        }
        LoginUser me = UserContext.get();
        if ("admin".equals(me.getRole())) {
            return;
        }
        // 兼容历史数据：owner 字段直接写了负责人姓名
        String display = StringUtils.hasText(me.getNickname()) ? me.getNickname() : me.getUsername();
        if (display.equals(module.getOwner()) || me.getUsername().equals(module.getOwner())) {
            return;
        }
        ProjectMember owner = memberMapper.selectOne(Wrappers.<ProjectMember>lambdaQuery()
                .eq(ProjectMember::getProjectId, moduleId)
                .eq(ProjectMember::getUserId, me.getId())
                .last("limit 1"));
        if (owner == null) {
            throw new BizException(403, "只能维护自己负责的项目");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectModule create(ProjectModule module) {
        if (!canManage()) {
            throw new BizException(403, "只有管理员或项目负责人可以新增项目");
        }
        if (!StringUtils.hasText(module.getCode()) || !StringUtils.hasText(module.getName())) {
            throw new BizException(400, "项目编码和名称必填");
        }
        module.setId(null);
        module.setCode(module.getCode().trim());
        LoginUser me = UserContext.get();
        // 负责人只能在自己所属团队下建项目；管理员可不指定团队
        if ("manager".equals(me.getRole()) && me.getDeptId() != null) {
            module.setDeptId(me.getDeptId());
        } else if (module.getDeptId() == null) {
            module.setDeptId(me.getDeptId());
        }
        if (!StringUtils.hasText(module.getOwner())) {
            module.setOwner(StringUtils.hasText(me.getNickname()) ? me.getNickname() : me.getUsername());
        }
        if (module.getEnabled() == null) {
            module.setEnabled(1);
        }
        module.setIssuePassword(credentialCrypto.encrypt(module.getIssuePassword()));
        moduleMapper.insert(module);
        // 创建人固定作为项目负责人，之后可在成员列表里添加普通成员
        memberMapper.insert(ownerMember(module.getId(), me.getId()));
        return withoutPassword(module);
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectModule update(Long id, ProjectModule req) {
        assertCanManage(id);
        if (!StringUtils.hasText(req.getCode()) || !StringUtils.hasText(req.getName())) {
            throw new BizException(400, "项目编码和名称必填");
        }
        String storedPassword = moduleMapper.selectPasswordById(id);
        if (StringUtils.hasText(req.getIssuePassword())) {
            req.setIssuePassword(credentialCrypto.encrypt(req.getIssuePassword()));
        } else {
            req.setIssuePassword(storedPassword);
        }
        req.setId(id);
        moduleMapper.updateById(req);
        return withoutPassword(moduleMapper.selectById(id));
    }

    public ProjectCredential credential(Long id) {
        assertCanManage(id);
        ProjectModule module = moduleMapper.selectById(id);
        ProjectCredential credential = new ProjectCredential();
        credential.setModuleId(id);
        credential.setIssueUrl(module.getIssueUrl());
        credential.setIssueAccount(module.getIssueAccount());
        credential.setIssuePassword(credentialCrypto.decrypt(moduleMapper.selectPasswordById(id)));
        credential.setConfigJson(module.getConfigJson());
        credential.setRepo(module.getRepo());
        credential.setDefaultBranch(module.getDefaultBranch());
        credential.setLocalPath(module.getLocalPath());
        credential.setAgentInstructions(module.getAgentInstructions());
        credential.setDefaultProvider(module.getDefaultProvider());
        return credential;
    }

    /** 保存项目级 AI 配置：Agent 说明书与默认 Provider，保存后下一轮执行即刻生效 */
    @Transactional(rollbackFor = Exception.class)
    public ProjectModule saveAiConfig(Long id, ProjectCredential req) {
        assertCanManage(id);
        ProjectModule module = moduleMapper.selectById(id);
        if (module == null) {
            throw new BizException(404, "项目不存在");
        }
        if (req != null) {
            if (req.getAgentInstructions() != null) {
                String instructions = req.getAgentInstructions().trim();
                module.setAgentInstructions(instructions.isEmpty() ? null : instructions);
            }
            if (req.getDefaultProvider() != null) {
                String provider = req.getDefaultProvider().trim();
                module.setDefaultProvider(provider.isEmpty() ? null : provider);
            }
        }
        moduleMapper.updateById(module);
        return withoutPassword(module);
    }

    /** 测试项目配置的本地 Git 工作副本是否可连接，不修改任何代码 */
    public Map<String, Object> testRepoConnection(Long moduleId, Map<String, Object> req) {
        assertCanManage(moduleId);
        Map<String, Object> result = new HashMap<>();
        result.put("connected", false);
        String localPath = req == null ? null : asText(req.get("localPath"));
        if (!StringUtils.hasText(localPath)) {
            result.put("message", "未配置本地工作副本路径");
            return result;
        }
        Path path;
        try {
            path = Path.of(localPath).toAbsolutePath().normalize();
        } catch (Exception e) {
            result.put("message", "本地路径格式不正确：" + e.getMessage());
            return result;
        }
        result.put("localPath", path.toString());
        if (!Files.exists(path)) {
            result.put("message", "目录不存在：" + path);
            return result;
        }
        if (!Files.isDirectory(path)) {
            result.put("message", "该路径不是目录：" + path);
            return result;
        }
        try {
            String inside = runGit(path, "rev-parse", "--is-inside-work-tree");
            if (!"true".equalsIgnoreCase(inside.trim())) {
                result.put("message", "该目录不是 Git 工作副本");
                return result;
            }
            String branch = runGit(path, "branch", "--show-current");
            String remote = "";
            try {
                remote = runGit(path, "remote", "get-url", "origin");
            } catch (BizException ignored) {
                // 没有 origin 不影响本地连接，仅提示为空
            }
            result.put("connected", true);
            result.put("branch", branch.trim());
            result.put("remote", remote.trim());
            result.put("message", "连接成功");
        } catch (BizException e) {
            result.put("message", e.getMessage());
        }
        return result;
    }

    private String runGit(Path dir, String... args) {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(Arrays.asList(args));
        try {
            Process process = new ProcessBuilder(command)
                    .directory(dir.toFile())
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BizException("Git 检测超时");
            }
            if (process.exitValue() != 0) {
                throw new BizException("Git 检测失败：" + output);
            }
            return output;
        } catch (IOException e) {
            throw new BizException("无法执行 Git，请确认本机已安装 Git 并加入 PATH");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("Git 检测被中断");
        }
    }

    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    public List<ProjectMemberVO> members(Long moduleId) {
        accessService.assertAccess(moduleId);
        List<ProjectMember> rows = memberMapper.selectList(Wrappers.<ProjectMember>lambdaQuery()
                .eq(ProjectMember::getProjectId, moduleId)
                .orderByAsc(ProjectMember::getId));
        if (rows.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> userIds = rows.stream().map(ProjectMember::getUserId).distinct().toList();
        Map<Long, SysUser> users = userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(SysUser::getId, Function.identity(), (a, b) -> a));
        return rows.stream().map(row -> {
            SysUser user = users.get(row.getUserId());
            ProjectMemberVO vo = new ProjectMemberVO();
            vo.setUserId(row.getUserId());
            vo.setRole(row.getRole());
            if (user != null) {
                vo.setUsername(user.getUsername());
                vo.setNickname(user.getNickname());
                vo.setDeptId(user.getDeptId());
            }
            return vo;
        }).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public List<ProjectMemberVO> saveMembers(Long moduleId, ProjectMemberSaveRequest req) {
        assertCanManage(moduleId);
        Set<Long> ownerIds = memberMapper.selectList(Wrappers.<ProjectMember>lambdaQuery()
                        .eq(ProjectMember::getProjectId, moduleId)
                        .eq(ProjectMember::getRole, "OWNER"))
                .stream().map(ProjectMember::getUserId).collect(Collectors.toCollection(LinkedHashSet::new));
        memberMapper.delete(Wrappers.<ProjectMember>lambdaQuery()
                .eq(ProjectMember::getProjectId, moduleId)
                .eq(ProjectMember::getRole, "MEMBER"));
        if (req.getUserIds() != null) {
            req.getUserIds().stream()
                    .filter(id -> id != null && !ownerIds.contains(id))
                    .distinct()
                    .forEach(id -> memberMapper.insert(member(moduleId, id, "MEMBER")));
        }
        return members(moduleId);
    }

    private ProjectMember ownerMember(Long moduleId, Long userId) {
        return member(moduleId, userId, "OWNER");
    }

    private ProjectMember member(Long moduleId, Long userId, String role) {
        ProjectMember member = new ProjectMember();
        member.setProjectId(moduleId);
        member.setUserId(userId);
        member.setRole(role);
        return member;
    }

    private ProjectModule withoutPassword(ProjectModule module) {
        if (module != null) {
            module.setIssuePassword(null);
        }
        return module;
    }
}
