package cn.bugflow.task.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.task.dto.AiProviderSaveRequest;
import cn.bugflow.task.entity.AiProvider;
import cn.bugflow.task.service.AiProviderService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * AI Provider 控制台：查看/启停/热更新 Provider 配置，保存后无需重启后端。
 * 本机路径字段（pythonPath/bridgeScript/command/localPath）优先取本机环境变量，互不覆盖。
 */
@RestController
@RequestMapping("/api/ai-providers")
@RequiredArgsConstructor
public class AiProviderController {

    private final AiProviderService providerService;

    @GetMapping
    public R<List<AiProvider>> list() {
        return R.ok(providerService.list());
    }

    @PutMapping("/{id}")
    public R<AiProvider> save(@PathVariable Long id, @RequestBody AiProviderSaveRequest req) {
        return R.ok(providerService.save(id, req));
    }

    @PostMapping("/{id}/test")
    public R<Map<String, Object>> test(@PathVariable Long id) {
        return R.ok(providerService.test(id));
    }
}
