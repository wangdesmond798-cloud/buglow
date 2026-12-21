package cn.bugflow.bug.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单个项目的问题记录系统连接信息 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ZentaoConnection {
    private String baseUrl;
    private String account;
    private String password;

    public boolean configured() {
        return baseUrl != null && !baseUrl.isBlank();
    }
}
