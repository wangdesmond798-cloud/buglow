package cn.bugflow.system.service;

import cn.bugflow.framework.auth.LoginUser;
import cn.bugflow.framework.auth.SysUser;
import cn.bugflow.framework.auth.SysUserMapper;
import cn.bugflow.framework.auth.UserContext;
import cn.bugflow.framework.common.BizException;
import cn.bugflow.framework.common.R;
import cn.bugflow.system.dto.PageQuery;
import cn.bugflow.system.dto.RoleSaveRequest;
import cn.bugflow.system.dto.UserSaveRequest;
import cn.bugflow.system.entity.*;
import cn.bugflow.system.mapper.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SystemService {
    private static final String DEFAULT_PASSWORD = "123456";
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final SysDeptMapper deptMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleMenuMapper roleMenuMapper;

    // ---------------- 用户管理 ----------------

    public IPage<SysUser> pageUsers(PageQuery q) {
        LambdaQueryWrapper<SysUser> w = Wrappers.<SysUser>lambdaQuery();
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            w.and(x -> x.like(SysUser::getUsername, kw).or().like(SysUser::getNickname, kw));
        }
        w.orderByAsc(SysUser::getId);
        return userMapper.selectPage(new Page<>(q.getPageNum(), q.getPageSize()), w);
    }

    public List<Long> userRoleIds(Long userId) {
        return userRoleMapper.selectList(Wrappers.<SysUserRole>lambdaQuery()
                        .eq(SysUserRole::getUserId, userId))
                .stream().map(SysUserRole::getRoleId).collect(Collectors.toList());
    }

    @Transactional(rollbackFor = Exception.class)
    public SysUser saveUser(UserSaveRequest req) {
        requireAdmin();
        SysUser user;
        if (req.getId() == null) {
            if (!StringUtils.hasText(req.getUsername()) || !StringUtils.hasText(req.getPassword())) {
                throw new BizException(400, "新建用户时账号和密码必填");
            }
            if (userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                    .eq(SysUser::getUsername, req.getUsername().trim())) != null) {
                throw new BizException(400, "账号已存在");
            }
            user = new SysUser();
            user.setUsername(req.getUsername().trim());
            user.setPassword(passwordEncoder.encode(req.getPassword()));
            user.setCreatedAt(LocalDateTime.now());
        } else {
            user = userMapper.selectById(req.getId());
            if (user == null) {
                throw new BizException(404, "用户不存在");
            }
            if (StringUtils.hasText(req.getUsername()) && !req.getUsername().trim().equals(user.getUsername())) {
                if (userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                        .eq(SysUser::getUsername, req.getUsername().trim())) != null) {
                    throw new BizException(400, "账号已存在");
                }
                user.setUsername(req.getUsername().trim());
            }
            if (StringUtils.hasText(req.getPassword())) {
                user.setPassword(passwordEncoder.encode(req.getPassword()));
            }
        }
        user.setNickname(req.getNickname());
        user.setRole(StringUtils.hasText(req.getRole()) ? req.getRole() : "user");
        user.setDeptId(req.getDeptId());
        user.setPhone(req.getPhone());
        user.setEmail(req.getEmail());
        user.setEnabled(req.getEnabled() == null ? 1 : req.getEnabled());
        user.setUpdatedAt(LocalDateTime.now());
        if (req.getId() == null) {
            userMapper.insert(user);
        } else {
            userMapper.updateById(user);
        }
        if (req.getRoleIds() != null) {
            userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, user.getId()));
            req.getRoleIds().stream().filter(Objects::nonNull).forEach(roleId ->
                    userRoleMapper.insert(new SysUserRole(user.getId(), roleId)));
        } else {
            // 未手动勾选角色绑定时，按主角色自动同步，保证菜单权限与角色一致
            String code = StringUtils.hasText(req.getRole()) ? req.getRole() : "user";
            SysRole bound = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery()
                    .eq(SysRole::getCode, code).last("limit 1"));
            userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, user.getId()));
            if (bound != null) {
                userRoleMapper.insert(new SysUserRole(user.getId(), bound.getId()));
            }
        }
        return user;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(Long id) {
        requireAdmin();
        LoginUser me = currentUser();
        if (me.getId().equals(id)) {
            throw new BizException(400, "不能删除当前登录账号");
        }
        userMapper.deleteById(id);
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, id));
    }

    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(Long id) {
        requireAdmin();
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        user.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    // ---------------- 角色管理 ----------------

    public List<SysRole> listRoles() {
        return roleMapper.selectList(Wrappers.<SysRole>lambdaQuery().orderByAsc(SysRole::getId));
    }

    public List<Long> roleMenuIds(Long roleId) {
        return roleMenuMapper.selectList(Wrappers.<SysRoleMenu>lambdaQuery()
                        .eq(SysRoleMenu::getRoleId, roleId))
                .stream().map(SysRoleMenu::getMenuId).collect(Collectors.toList());
    }

    @Transactional(rollbackFor = Exception.class)
    public SysRole saveRole(RoleSaveRequest req) {
        requireAdmin();
        SysRole role;
        if (req.getId() == null) {
            if (!StringUtils.hasText(req.getName()) || !StringUtils.hasText(req.getCode())) {
                throw new BizException(400, "角色名称和编码必填");
            }
            if (roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery().eq(SysRole::getCode, req.getCode().trim())) != null) {
                throw new BizException(400, "角色编码已存在");
            }
            role = new SysRole();
            role.setCode(req.getCode().trim());
        } else {
            role = roleMapper.selectById(req.getId());
            if (role == null) {
                throw new BizException(404, "角色不存在");
            }
        }
        role.setName(req.getName());
        role.setDescription(req.getDescription());
        role.setEnabled(req.getEnabled() == null ? 1 : req.getEnabled());
        if (req.getId() == null) {
            roleMapper.insert(role);
        } else {
            roleMapper.updateById(role);
        }
        if (req.getMenuIds() != null) {
            roleMenuMapper.delete(Wrappers.<SysRoleMenu>lambdaQuery().eq(SysRoleMenu::getRoleId, role.getId()));
            req.getMenuIds().stream().filter(Objects::nonNull).forEach(menuId ->
                    roleMenuMapper.insert(new SysRoleMenu(role.getId(), menuId)));
        }
        return role;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteRole(Long id) {
        requireAdmin();
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BizException(404, "角色不存在");
        }
        if ("admin".equals(role.getCode())) {
            throw new BizException(400, "内置管理员角色不可删除");
        }
        roleMapper.deleteById(id);
        roleMenuMapper.delete(Wrappers.<SysRoleMenu>lambdaQuery().eq(SysRoleMenu::getRoleId, id));
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getRoleId, id));
    }

    // ---------------- 菜单管理 ----------------

    public List<SysMenu> listMenus() {
        return menuMapper.selectList(Wrappers.<SysMenu>lambdaQuery().orderByAsc(SysMenu::getSort, SysMenu::getId));
    }

    /** 当前用户可见菜单：admin 全部；其他角色按角色-菜单授权 */
    public List<SysMenu> myMenus() {
        LoginUser me = currentUser();
        if ("admin".equals(me.getRole())) {
            return listMenus();
        }
        List<Long> roleIds = userRoleIds(me.getId());
        if (roleIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> menuIds = roleMenuMapper.selectList(Wrappers.<SysRoleMenu>lambdaQuery()
                        .in(SysRoleMenu::getRoleId, roleIds))
                .stream().map(SysRoleMenu::getMenuId).distinct().collect(Collectors.toList());
        if (menuIds.isEmpty()) {
            return Collections.emptyList();
        }
        return menuMapper.selectList(Wrappers.<SysMenu>lambdaQuery().in(SysMenu::getId, menuIds)
                .orderByAsc(SysMenu::getSort, SysMenu::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public SysMenu saveMenu(SysMenu menu) {
        requireAdmin();
        if (menu.getId() == null) {
            if (!StringUtils.hasText(menu.getName())) {
                throw new BizException(400, "菜单名称必填");
            }
            if (menu.getType() == null) {
                menu.setType("M");
            }
            if (menu.getVisible() == null) {
                menu.setVisible(1);
            }
            if (menu.getEnabled() == null) {
                menu.setEnabled(1);
            }
            if (menu.getParentId() == null) {
                menu.setParentId(0L);
            }
            menu.setCreatedAt(LocalDateTime.now());
            menuMapper.insert(menu);
        } else {
            menu.setUpdatedAt(LocalDateTime.now());
            menuMapper.updateById(menu);
        }
        return menu;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteMenu(Long id) {
        requireAdmin();
        if (menuMapper.selectCount(Wrappers.<SysMenu>lambdaQuery().eq(SysMenu::getParentId, id)) > 0) {
            throw new BizException(400, "存在子菜单，不能删除");
        }
        menuMapper.deleteById(id);
        roleMenuMapper.delete(Wrappers.<SysRoleMenu>lambdaQuery().eq(SysRoleMenu::getMenuId, id));
    }

    // ---------------- 部门管理 ----------------

    public List<SysDept> listDepts() {
        return deptMapper.selectList(Wrappers.<SysDept>lambdaQuery().orderByAsc(SysDept::getSort, SysDept::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public SysDept saveDept(SysDept dept) {
        requireAdmin();
        if (dept.getId() == null) {
            if (!StringUtils.hasText(dept.getName())) {
                throw new BizException(400, "部门名称必填");
            }
            if (dept.getParentId() == null) {
                dept.setParentId(0L);
            }
            if (dept.getEnabled() == null) {
                dept.setEnabled(1);
            }
            dept.setCreatedAt(LocalDateTime.now());
            deptMapper.insert(dept);
        } else {
            dept.setUpdatedAt(LocalDateTime.now());
            deptMapper.updateById(dept);
        }
        return dept;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDept(Long id) {
        requireAdmin();
        if (deptMapper.selectCount(Wrappers.<SysDept>lambdaQuery().eq(SysDept::getParentId, id)) > 0) {
            throw new BizException(400, "存在子部门，不能删除");
        }
        if (userMapper.selectCount(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getDeptId, id)) > 0) {
            throw new BizException(400, "部门下存在用户，不能删除");
        }
        deptMapper.deleteById(id);
    }

    // ---------------- 内部方法 ----------------

    private LoginUser currentUser() {
        LoginUser user = UserContext.get();
        if (user == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        return user;
    }

    private void requireAdmin() {
        if (!"admin".equals(currentUser().getRole())) {
            throw new BizException(403, "需要管理员权限");
        }
    }
}
