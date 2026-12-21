package cn.bugflow.bug.controller;

import cn.bugflow.bug.dto.RequirementQuery;
import cn.bugflow.bug.entity.Requirement;
import cn.bugflow.bug.service.RequirementService;
import cn.bugflow.framework.common.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/requirements")
@RequiredArgsConstructor
public class RequirementController {

    private final RequirementService requirementService;

    @GetMapping
    public R<?> list(RequirementQuery query) {
        return R.ok(requirementService.list(query));
    }

    @GetMapping("/{id}")
    public R<Requirement> detail(@PathVariable Long id) {
        return R.ok(requirementService.detail(id));
    }

    @PostMapping
    public R<Requirement> create(@RequestBody Requirement req) {
        return R.ok(requirementService.create(req));
    }

    @PutMapping("/{id}")
    public R<Requirement> update(@PathVariable Long id, @RequestBody Requirement req) {
        return R.ok(requirementService.update(id, req));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        requirementService.delete(id);
        return R.ok();
    }
}
