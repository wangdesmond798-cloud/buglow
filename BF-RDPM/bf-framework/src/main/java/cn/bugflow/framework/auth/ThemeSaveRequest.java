package cn.bugflow.framework.auth;

import lombok.Data;

/** 界面设计配置保存请求：settings 为前端主题配置 JSON 字符串 */
@Data
public class ThemeSaveRequest {
    private String settings;
}
