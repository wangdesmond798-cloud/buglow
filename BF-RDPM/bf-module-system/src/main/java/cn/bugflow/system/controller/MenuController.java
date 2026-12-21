package cn.bugflow.system.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.system.entity.SysMenu;
import cn.bugflow.system.service.SystemService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/menus")
@RequiredArgsConstructor
public class MenuController {
    private final SystemService systemService;

    @GetMapping
    public R<List<SysMenu>> list() {
        return R.ok(systemService.listMenus());
    }

    @GetMapping("/my")
    public R<List<SysMenu>> myMenus() {
        return R.ok(systemService.myMenus());
    }

    @PostMapping
    public R<SysMenu> create(@RequestBody SysMenu menu) {
        menu.setId(null);
        return R.ok(systemService.saveMenu(menu));
    }

    @PutMapping("/{id}")
    public R<SysMenu> update(@PathVariable Long id, @RequestBody SysMenu menu) {
        menu.setId(id);
        return R.ok(systemService.saveMenu(menu));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        systemService.deleteMenu(id);
        return R.ok();
    }
}
