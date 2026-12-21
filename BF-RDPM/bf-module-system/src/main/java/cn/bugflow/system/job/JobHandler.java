package cn.bugflow.system.job;

/** 定时任务处理器：用 handlerName 在 JobScheduler 中注册 */
public interface JobHandler {
    /** 数据库中的处理器名称，必须唯一 */
    String name();

    /** 执行一次任务，返回值写入调度日志的 result 字段 */
    String execute(String param) throws Exception;
}
