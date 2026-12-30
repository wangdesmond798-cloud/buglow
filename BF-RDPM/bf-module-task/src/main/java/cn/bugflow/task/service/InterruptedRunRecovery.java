package cn.bugflow.task.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** 启动时回收本机上次退出时中断的任务、批次和派单计划，不触碰其他电脑上的执行 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class InterruptedRunRecovery implements ApplicationRunner {

    private final RunJournal journal;
    private final TaskService taskService;
    private final BatchFixService batchFixService;
    private final CodexDispatchService dispatchService;

    @Override
    public void run(ApplicationArguments args) {
        journal.recover(e -> {
            try {
                switch (e.type()) {
                    case RunJournal.TASK -> taskService.recoverInterrupted(e.id(), e.key());
                    case RunJournal.BATCH -> batchFixService.recoverInterrupted(e.id(), e.key());
                    case RunJournal.PLAN -> dispatchService.recoverInterrupted(e.id(), e.key());
                    default -> { }
                }
                log.info("已检查中断记录 type={} id={}", e.type(), e.id());
                return true;
            } catch (Exception ex) {
                log.warn("回收中断记录失败 type={} id={} reason={}", e.type(), e.id(), ex.getMessage());
                return false;
            }
        });
    }
}
