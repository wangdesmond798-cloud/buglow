package cn.bugflow.system.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.system.entity.SysDept;
import cn.bugflow.system.service.SystemService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/depts")
@RequiredArgsConstructor
public class DeptController {
    private final SystemService systemService;

    @GetMapping
    public R<List<SysDept>> list() {
        return R.ok(systemService.listDepts());
    }

    @PostMapping
    public R<SysDept> create(@RequestBody SysDept dept) {
        dept.setId(null);
        return R.ok(systemService.saveDept(dept));
    }

    @PutMapping("/{id}")
    public R<SysDept> update(@PathVariable Long id, @RequestBody SysDept dept) {
        dept.setId(id);
        return R.ok(systemService.saveDept(dept));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        systemService.deleteDept(id);
        return R.ok();
    }
}
