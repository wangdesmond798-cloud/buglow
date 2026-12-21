package cn.bugflow.system.job;

import cn.bugflow.bug.dto.SyncResult;
import cn.bugflow.bug.service.SyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 禅道缺陷同步任务：把原有的 @Scheduled 同步改造成页面可配置的定时任务 */
@Component
@RequiredArgsConstructor
public class ZentaoSyncJobHandler implements JobHandler {
    private final SyncService syncService;

    @Override
    public String name() {
        return "zentaoSyncJob";
    }

    @Override
    public String execute(String param) {
        SyncResult result = syncService.sync();
        return "禅道同步完成：拉取 " + result.getFetched() + " 条，新增 " + result.getInserted()
                + " 条，更新 " + result.getUpdated() + " 条，跳过 " + result.getSkipped() + " 条"
                + (result.getError() == null ? "" : "，异常：" + result.getError());
    }
}
