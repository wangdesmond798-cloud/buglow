package cn.bugflow.bug.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.bug.dto.SyncResult;
import cn.bugflow.bug.entity.SyncLog;
import cn.bugflow.bug.service.SyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/sync")
@RequiredArgsConstructor
public class SyncController {

    private final SyncService syncService;

    @PostMapping("/run")
    public R<SyncResult> run() {
        return R.ok(syncService.sync());
    }

    @GetMapping("/logs")
    public R<List<SyncLog>> logs() {
        return R.ok(syncService.recentLogs());
    }

    /** 禅道操作历史后台补拉进度 */
    @GetMapping("/history-status")
    public R<Map<String, Object>> historyStatus() {
        return R.ok(syncService.historyStatus());
    }

    /** 手动补拉全部本地缺陷的禅道操作历史（含备注与截图） */
    @PostMapping("/history/sync-all")
    public R<Map<String, Object>> syncAllHistories() {
        return R.ok(syncService.syncAllHistories());
    }
}
