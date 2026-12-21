package cn.bugflow.system.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.system.dto.RoleSaveRequest;
import cn.bugflow.system.entity.SysRole;
import cn.bugflow.system.service.SystemService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/roles")
@RequiredArgsConstructor
public class RoleController {
    private final SystemService systemService;

    @GetMapping
    public R<List<SysRole>> list() {
        return R.ok(systemService.listRoles());
    }

    @GetMapping("/{id}/menus")
    public R<List<Long>> menus(@PathVariable Long id) {
        return R.ok(systemService.roleMenuIds(id));
    }

    @PostMapping
    public R<SysRole> create(@RequestBody RoleSaveRequest req) {
        req.setId(null);
        return R.ok(systemService.saveRole(req));
    }

    @PutMapping("/{id}")
    public R<SysRole> update(@PathVariable Long id, @RequestBody RoleSaveRequest req) {
        req.setId(id);
        return R.ok(systemService.saveRole(req));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        systemService.deleteRole(id);
        return R.ok();
    }
}
