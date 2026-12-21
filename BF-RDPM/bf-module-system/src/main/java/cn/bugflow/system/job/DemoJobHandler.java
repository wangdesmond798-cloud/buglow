package cn.bugflow.system.job;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** 连通性验证任务：可在页面直接执行一次，确认调度与日志链路正常 */
@Component
public class DemoJobHandler implements JobHandler {
    @Override
    public String name() {
        return "demoJob";
    }

    @Override
    public String execute(String param) {
        return "演示任务执行成功，参数：" + (param == null || param.isBlank() ? "无" : param)
                + "，时间：" + LocalDateTime.now();
    }
}
