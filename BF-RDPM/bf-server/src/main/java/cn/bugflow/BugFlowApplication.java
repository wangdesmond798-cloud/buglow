package cn.bugflow;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@MapperScan({"cn.bugflow.framework.audit", "cn.bugflow.framework.auth", "cn.bugflow.bug.mapper", "cn.bugflow.task.mapper", "cn.bugflow.system.mapper"})
@EnableScheduling
public class BugFlowApplication {
    public static void main(String[] args) {
        SpringApplication.run(BugFlowApplication.class, args);
    }
}
