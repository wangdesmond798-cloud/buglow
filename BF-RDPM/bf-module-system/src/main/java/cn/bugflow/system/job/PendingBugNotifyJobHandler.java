package cn.bugflow.system.job;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.bug.mapper.BugMapper;
import cn.bugflow.system.service.NotifyService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 待修复缺陷提醒：每天定时给所有启用账号发送站内信 */
@Component
@RequiredArgsConstructor
public class PendingBugNotifyJobHandler implements JobHandler {
    private final BugMapper bugMapper;
    private final NotifyService notifyService;

    @Override
    public String name() {
        return "pendingBugNotifyJob";
    }

    @Override
    public String execute(String param) {
        Long count = bugMapper.selectCount(Wrappers.<Bug>lambdaQuery()
                .eq(Bug::getFixStatus, "PENDING"));
        long pending = count == null ? 0L : count;
        int sent = notifyService.sendToAllActiveUsers(
                "PENDING_BUG_REMIND",
                Map.of("count", pending),
                "当前共有 ${count} 条待修复缺陷，请及时处理。",
                1);
        return "待修复缺陷提醒已发送给 " + sent + " 位用户，待修复数：" + pending;
    }
}
