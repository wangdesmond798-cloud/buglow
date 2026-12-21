package cn.bugflow.system.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.framework.auth.SysUser;
import cn.bugflow.system.dto.PageQuery;
import cn.bugflow.system.dto.UserSaveRequest;
import cn.bugflow.system.service.SystemService;
import com.baomidou.mybatisplus.core.metadata.IPage;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {
    private final SystemService systemService;

    @GetMapping
    public R<IPage<SysUser>> page(PageQuery q) {
        return R.ok(systemService.pageUsers(q));
    }

    @GetMapping("/{id}/roles")
    public R<List<Long>> roles(@PathVariable Long id) {
        return R.ok(systemService.userRoleIds(id));
    }

    @PostMapping
    public R<SysUser> create(@RequestBody UserSaveRequest req) {
        req.setId(null);
        return R.ok(systemService.saveUser(req));
    }

    @PutMapping("/{id}")
    public R<SysUser> update(@PathVariable Long id, @RequestBody UserSaveRequest req) {
        req.setId(id);
        return R.ok(systemService.saveUser(req));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        systemService.deleteUser(id);
        return R.ok();
    }

    @PostMapping("/{id}/reset-password")
    public R<Void> resetPassword(@PathVariable Long id) {
        systemService.resetPassword(id);
        return R.ok();
    }
}
