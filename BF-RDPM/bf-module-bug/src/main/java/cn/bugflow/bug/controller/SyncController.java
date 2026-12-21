package cn.bugflow.bug.controller;

import cn.bugflow.framework.common.R;
import cn.bugflow.bug.dto.SyncResult;
import cn.bugflow.bug.entity.SyncLog;
import cn.bugflow.bug.service.SyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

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
}
