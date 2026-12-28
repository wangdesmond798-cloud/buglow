package cn.bugflow.bug.service;

import cn.bugflow.bug.dto.ZentaoConnection;
import cn.bugflow.framework.common.BizException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 禅道 REST API v1 轻量客户端。
 * 官方接口：POST /api.php/v1/tokens 获取 token；GET /api.php/v1/products/{id}/bugs 拉取缺陷；
 * GET /api.php/v1/products/{id}/stories 拉取需求。
 * 支持每个项目使用自己的地址/账号/密码；未配置的项目回退到全局环境变量。
 */
@Slf4j
@Component
public class ZentaoClient {

    @Value("${zentao.base-url:}")
    private String baseUrl;
    @Value("${zentao.account:}")
    private String account;
    @Value("${zentao.password:}")
    private String password;

    private final ConcurrentMap<String, TokenEntry> tokenCache = new ConcurrentHashMap<>();
    /** 老版 session JSON 通道缓存（获取操作历史/评论用），按 baseUrl+账号隔离 */
    private final ConcurrentMap<String, SessionEntry> sessionCache = new ConcurrentHashMap<>();
    /** RestClient 内置连接池，按 baseUrl 复用，避免每次新建导致连接反复握手 */
    private final ConcurrentMap<String, RestClient> clientCache = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    public ZentaoClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 全局默认连接，供未单独配置凭证的项目使用 */
    public ZentaoConnection defaultConnection() {
        return new ZentaoConnection(baseUrl, account, password);
    }

    private void checkConfig(ZentaoConnection conn) {
        if (conn == null || conn.getBaseUrl() == null || conn.getBaseUrl().isBlank()) {
            throw new BizException("禅道未配置：请在项目配置中填写问题记录地址，或设置 ZENTAO_BASE_URL");
        }
    }

    private RestClient client(ZentaoConnection conn) {
        String base = conn.getBaseUrl().trim();
        return clientCache.computeIfAbsent(base, k -> {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(15000);
            factory.setReadTimeout(30000);
            return RestClient.builder().baseUrl(k).requestFactory(factory).build();
        });
    }

    @SuppressWarnings("unchecked")
    public String token(ZentaoConnection conn) {
        checkConfig(conn);
        String key = conn.getBaseUrl().trim() + "|" + (conn.getAccount() == null ? "" : conn.getAccount());
        TokenEntry cached = tokenCache.get(key);
        if (cached != null && System.currentTimeMillis() < cached.expireAt) {
            return cached.token;
        }
        Map<String, Object> body = Map.of("account", conn.getAccount() == null ? "" : conn.getAccount(),
                "password", conn.getPassword() == null ? "" : conn.getPassword());
        Map<String, Object> resp = client(conn).post()
                .uri("/api.php/v1/tokens")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);
        if (resp == null || resp.get("token") == null) {
            throw new BizException("禅道 token 获取失败：请检查项目配置中的账号、密码与禅道版本（需 16.5+）");
        }
        String token = String.valueOf(resp.get("token"));
        tokenCache.put(key, new TokenEntry(token, System.currentTimeMillis() + 25 * 60 * 1000L));
        return token;
    }

    /** 下载禅道附件（图片），返回字节与内容类型 */
    public FileBytes downloadFile(ZentaoConnection conn, String fileId) {
        checkConfig(conn);
        byte[] bytes = client(conn).get()
                .uri(uri -> uri.path("/api.php/v1/files/{fileId}").build(fileId))
                .header("Token", token(conn))
                .retrieve()
                .body(byte[].class);
        return new FileBytes(bytes == null ? new byte[0] : bytes);
    }

    /** 老版 session 通道下载附件（历史记录中的 file-read-{id}.png 图片兜底） */
    public FileBytes downloadFileLegacy(ZentaoConnection conn, String fileId) {
        checkConfig(conn);
        String sid = sessionQuery(conn);
        String base = conn.getBaseUrl().trim().replaceAll("/+$", "");
        byte[] bytes = client(conn).get()
                .uri(URI.create(base + "/file-read-" + fileId + ".png?" + sid))
                .retrieve()
                .body(byte[].class);
        return new FileBytes(bytes == null ? new byte[0] : bytes);
    }

    /** 禅道文件下载结果 */
    public record FileBytes(byte[] bytes) {
        public boolean isEmpty() {
            return bytes == null || bytes.length == 0;
        }
    }

    public List<Map<String, Object>> fetchBugs(Long productId, int page, int limit) {
        return fetchBugs(defaultConnection(), productId, page, limit);
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> fetchBugs(ZentaoConnection conn, Long productId, int page, int limit) {
        Map<String, Object> resp = client(conn).get()
                .uri(uri -> uri.path("/api.php/v1/products/{productId}/bugs")
                        .queryParam("page", page)
                        .queryParam("limit", limit)
                        .build(productId))
                .header("Token", token(conn))
                .retrieve()
                .body(Map.class);
        if (resp == null || !(resp.get("bugs") instanceof List<?> list)) {
            return List.of();
        }
        return (List<Map<String, Object>>) list;
    }

    /** 按项目维度拉取缺陷（禅道项目 bug 挂在 project 下，产品维度接口查不到） */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> fetchProjectBugs(ZentaoConnection conn, Long projectId, int page, int limit) {
        Map<String, Object> resp = client(conn).get()
                .uri(uri -> uri.path("/api.php/v1/projects/{projectId}/bugs")
                        .queryParam("page", page)
                        .queryParam("limit", limit)
                        .build(projectId))
                .header("Token", token(conn))
                .retrieve()
                .body(Map.class);
        if (resp == null || !(resp.get("bugs") instanceof List<?> list)) {
            return List.of();
        }
        return (List<Map<String, Object>>) list;
    }

    /** 按项目维度拉取需求 */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> fetchProjectStories(ZentaoConnection conn, Long projectId, int page, int limit) {
        Map<String, Object> resp = client(conn).get()
                .uri(uri -> uri.path("/api.php/v1/projects/{projectId}/stories")
                        .queryParam("page", page)
                        .queryParam("limit", limit)
                        .build(projectId))
                .header("Token", token(conn))
                .retrieve()
                .body(Map.class);
        if (resp == null || !(resp.get("stories") instanceof List<?> list)) {
            return List.of();
        }
        return (List<Map<String, Object>>) list;
    }

    public List<Map<String, Object>> fetchStories(Long productId, int page, int limit) {
        return fetchStories(defaultConnection(), productId, page, limit);
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> fetchStories(ZentaoConnection conn, Long productId, int page, int limit) {
        Map<String, Object> resp = client(conn).get()
                .uri(uri -> uri.path("/api.php/v1/products/{productId}/stories")
                        .queryParam("page", page)
                        .queryParam("limit", limit)
                        .build(productId))
                .header("Token", token(conn))
                .retrieve()
                .body(Map.class);
        if (resp == null || !(resp.get("stories") instanceof List<?> list)) {
            return List.of();
        }
        return (List<Map<String, Object>>) list;
    }

    /**
     * 通过禅道 session JSON 通道获取缺陷完整页面数据（含 actions 操作历史与评论）。
     * REST API v1 的 bug 列表与详情均不返回 actions，故此处走禅道官方的 session 调用方式。
     * 任何异常都降级返回 null，不影响 REST 主同步流程。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> fetchBugViewJson(ZentaoConnection conn, Long bugId) {
        checkConfig(conn);
        if (bugId == null) return null;
        String base = conn.getBaseUrl().trim().replaceAll("/+$", "");
        try {
            String sid = sessionQuery(conn);
            Map<String, Object> resp = unwrapData(getJson(client(conn), base + "/bug-view-" + bugId + ".json?" + sid));
            if (resp != null && "success".equalsIgnoreCase(String.valueOf(resp.get("status")))) {
                return resp;
            }
            resp = unwrapData(getJson(client(conn), base + "/index.php?m=bug&f=view&id=" + bugId + "&t=json&" + sid));
            if (resp != null) {
                return resp;
            }
        } catch (Exception e) {
            log.warn("禅道 session JSON 获取缺陷历史失败 bugId={}: {}", bugId, e.getMessage());
        }
        // 新版禅道 REST 详情兜底（部分版本 detail 返回 actions）
        try {
            return client(conn).get()
                    .uri(uri -> uri.path("/api.php/v1/bugs/{bugId}").build(bugId))
                    .header("Token", token(conn))
                    .retrieve().body(Map.class);
        } catch (Exception e) {
            log.warn("禅道 REST 详情获取缺陷历史失败 bugId={}: {}", bugId, e.getMessage());
            return null;
        }
    }

    /** 获取/复用禅道 session（POST 登录，失败降级 GET），返回可直接拼到 URL 的 sid 查询串 */
    private String sessionQuery(ZentaoConnection conn) {
        String key = conn.getBaseUrl().trim() + "|" + (conn.getAccount() == null ? "" : conn.getAccount());
        SessionEntry cached = sessionCache.get(key);
        if (cached != null && System.currentTimeMillis() < cached.expireAt) {
            return cached.sidQuery;
        }
        sessionCache.remove(key);
        String base = conn.getBaseUrl().trim().replaceAll("/+$", "");
        RestClient client = client(conn);
        Map<String, Object> resp = getJson(client, base + "/api-getsessionid.json");
        Map<String, Object> data = resp == null ? null : asMap(resp.get("data"));
        if (data == null || data.get("sessionID") == null) {
            throw new BizException("禅道 sessionID 获取失败，请检查问题记录地址是否正确");
        }
        String sessionName = String.valueOf(data.getOrDefault("sessionName", "zentaosid"));
        String sessionID = String.valueOf(data.get("sessionID"));
        String sidQuery = sessionName + "=" + URLEncoder.encode(sessionID, StandardCharsets.UTF_8);

        String user = conn.getAccount() == null ? "" : conn.getAccount();
        String pwd = conn.getPassword() == null ? "" : conn.getPassword();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("account", user);
        form.add("password", pwd);
        Map<String, Object> login = client.post()
                .uri(URI.create(base + "/user-login.json?" + sidQuery))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve().body(Map.class);
        if (login == null || !"success".equalsIgnoreCase(String.valueOf(login.get("status")))) {
            String acc = URLEncoder.encode(user, StandardCharsets.UTF_8);
            String encodedPwd = URLEncoder.encode(pwd, StandardCharsets.UTF_8);
            login = getJson(client, base + "/user-login.json?" + sidQuery + "&account=" + acc + "&password=" + encodedPwd);
        }
        if (login == null || !"success".equalsIgnoreCase(String.valueOf(login.get("status")))) {
            throw new BizException("禅道 session 登录失败，请检查账号密码或 API 权限");
        }
        sessionCache.put(key, new SessionEntry(sidQuery, System.currentTimeMillis() + 20 * 60 * 1000L));
        return sidQuery;
    }

    /** 禅道老版 session JSON 的 data 常为二次编码的 JSON 字符串，兼容 Map 与字符串两种形态 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) return (Map<String, Object>) map;
        if (value instanceof String text && !text.isBlank()) {
            try {
                Object parsed = objectMapper.readValue(text, Object.class);
                if (parsed instanceof Map<?, ?> map) return (Map<String, Object>) map;
            } catch (Exception e) {
                log.warn("禅道 JSON 字符串解析失败: {}", e.getMessage());
            }
        }
        return null;
    }

    /** 把响应中的 data 字段解包为 Map，便于上层统一读取 actions */
    private Map<String, Object> unwrapData(Map<String, Object> resp) {
        if (resp == null) return null;
        Map<String, Object> data = asMap(resp.get("data"));
        if (data != null) resp.put("data", data);
        return resp;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getJson(RestClient client, String url) {
        return client.get().uri(URI.create(url)).retrieve().body(Map.class);
    }

    private static class TokenEntry {
        private final String token;
        private final long expireAt;

        TokenEntry(String token, long expireAt) {
            this.token = token;
            this.expireAt = expireAt;
        }
    }

    private static class SessionEntry {
        private final String sidQuery;
        private final long expireAt;

        SessionEntry(String sidQuery, long expireAt) {
            this.sidQuery = sidQuery;
            this.expireAt = expireAt;
        }
    }
}
