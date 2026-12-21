package cn.bugflow.framework.auth;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import cn.bugflow.framework.audit.AuditService;
import cn.bugflow.framework.common.BizException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {
    public static final String DEFAULT_USERNAME = "admin";
    public static final String DEFAULT_PASSWORD = "admin123";
    public static final String ORG_DEFAULT_THEME_KEY = "org_default_theme";
    private static final int THEME_MAX_LENGTH = 20000;

    private final SysUserMapper userMapper;
    private final SysConfigMapper configMapper;
    private final TokenStore tokenStore;
    private final AuditService auditService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @PostConstruct
    public void initDefaultAdmin() {
        Long count = userMapper.selectCount(Wrappers.emptyWrapper());
        if (count != null && count > 0) {
            return;
        }
        SysUser admin = new SysUser();
        admin.setUsername(DEFAULT_USERNAME);
        admin.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        admin.setNickname("管理员");
        admin.setRole("admin");
        admin.setEnabled(1);
        admin.setCreatedAt(LocalDateTime.now());
        admin.setUpdatedAt(LocalDateTime.now());
        userMapper.insert(admin);
        log.warn("已初始化默认管理员账号 {} / {}，请登录后尽快修改密码", DEFAULT_USERNAME, DEFAULT_PASSWORD);
    }

    public LoginResult login(LoginRequest request) {
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, request.getUsername().trim()));
        if (user == null || user.getEnabled() == null || user.getEnabled() != 1
                || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new BizException(400, "用户名或密码错误");
        }
        user.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(user);

        LoginUser loginUser = LoginUser.from(user);
        String token = tokenStore.issue(loginUser);
        auditService.record(user.getUsername(), "LOGIN", "user", user.getId(), "用户登录");
        return new LoginResult(token, loginUser);
    }

    public LoginUser current() {
        LoginUser user = UserContext.get();
        if (user == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        return user;
    }

    public void logout(String token) {
        LoginUser user = UserContext.get();
        tokenStore.revoke(token);
        if (user != null) {
            auditService.record(user.getUsername(), "LOGOUT", "user", user.getId(), "用户退出");
        }
    }

    /** 读取当前用户的界面设计配置，未设置时返回 null */
    public String getTheme() {
        LoginUser me = current();
        SysUser user = userMapper.selectById(me.getId());
        return user == null ? null : user.getTheme();
    }

    /** 保存当前用户的界面设计配置 */
    @Transactional(rollbackFor = Exception.class)
    public void saveTheme(String settings) {
        LoginUser me = current();
        validateThemePayload(settings);
        SysUser user = userMapper.selectById(me.getId());
        if (user == null) {
            throw new BizException(401, "用户不存在，请重新登录");
        }
        user.setTheme(settings);
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    /** 读取组织默认主题（可匿名，供登录页与新用户继承） */
    public String getOrgDefaultTheme() {
        try {
            SysConfig config = configMapper.selectOne(Wrappers.<SysConfig>lambdaQuery()
                    .eq(SysConfig::getConfigKey, ORG_DEFAULT_THEME_KEY)
                    .last("limit 1"));
            return config == null ? null : config.getConfigValue();
        } catch (Exception e) {
            log.warn("读取组织默认主题失败（可能尚未建 sys_config 表）: {}", e.getMessage());
            return null;
        }
    }

    /** 管理员保存组织默认主题 */
    @Transactional(rollbackFor = Exception.class)
    public void saveOrgDefaultTheme(String settings) {
        LoginUser me = current();
        if (!"admin".equals(me.getRole())) {
            throw new BizException(403, "仅管理员可设置组织默认主题");
        }
        validateThemePayload(settings);
        try {
            SysConfig existed = configMapper.selectOne(Wrappers.<SysConfig>lambdaQuery()
                    .eq(SysConfig::getConfigKey, ORG_DEFAULT_THEME_KEY)
                    .last("limit 1"));
            if (existed == null) {
                SysConfig created = new SysConfig();
                created.setConfigKey(ORG_DEFAULT_THEME_KEY);
                created.setConfigValue(settings);
                created.setRemark("组织默认界面主题");
                created.setUpdatedAt(LocalDateTime.now());
                configMapper.insert(created);
            } else {
                existed.setConfigValue(settings);
                existed.setUpdatedAt(LocalDateTime.now());
                configMapper.updateById(existed);
            }
            auditService.record(me.getUsername(), "ORG_THEME_SAVE", "sys_config", null, "保存组织默认主题");
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(500, "保存组织默认主题失败，请先执行 sql/patch_sys_config.sql：" + e.getMessage());
        }
    }

    private void validateThemePayload(String settings) {
        if (settings != null && settings.length() > THEME_MAX_LENGTH) {
            throw new BizException(400, "界面设计配置内容过长");
        }
    }
}
