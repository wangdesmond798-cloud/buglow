package cn.bugflow.bug.service;

import cn.bugflow.bug.dto.ZentaoConnection;
import cn.bugflow.bug.entity.BugHistory;
import cn.bugflow.bug.mapper.BugHistoryMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 禅道缺陷历史记录（操作日志、备注、字段变更）拉取与查询 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BugHistoryService {

    private final ZentaoClient zentaoClient;
    private final BugHistoryMapper historyMapper;
    private final ZentaoHtmlSanitizer sanitizer;
    private final ZentaoImageService imageService;
    private final ObjectMapper objectMapper;

    public List<BugHistory> listByBug(Long sourceBugId) {
        if (sourceBugId == null) return List.of();
        return historyMapper.selectList(Wrappers.<BugHistory>lambdaQuery()
                .eq(BugHistory::getSourceBugId, sourceBugId)
                .orderByAsc(BugHistory::getActionDate)
                .orderByAsc(BugHistory::getActionId));
    }

    /** 已拉取过历史的禅道缺陷 ID 集合，用于跳过重复请求 */
    public Set<Long> syncedBugIds() {
        return historyMapper.selectList(Wrappers.<BugHistory>lambdaQuery()
                .select(BugHistory::getSourceBugId)).stream()
                .map(BugHistory::getSourceBugId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /** 从禅道 session JSON 补拉单个缺陷的操作历史并幂等落库；返回新增/更新条数，-1 表示禅道拉取失败 */
    public int sync(ZentaoConnection conn, Long sourceBugId) {
        if (conn == null || !conn.configured() || sourceBugId == null) return 0;
        Map<String, Object> view;
        try {
            view = zentaoClient.fetchBugViewJson(conn, sourceBugId);
        } catch (Exception e) {
            log.warn("拉取禅道缺陷历史失败 bugId={}: {}", sourceBugId, e.getMessage());
            return -1;
        }
        if (view == null) {
            log.warn("拉取禅道缺陷历史为空 bugId={}（检查禅道地址/账号密码/session JSON 权限）", sourceBugId);
            return -1;
        }
        List<Map<String, Object>> actions = extractActions(view);
        if (actions.isEmpty()) return 0;

        int changed = 0;
        for (Map<String, Object> item : actions) {
            try {
                Long actionId = asLong(item.get("id"));
                if (actionId == null) actionId = asLong(item.get("actionID"));
                if (actionId == null) continue;

                BugHistory row = new BugHistory();
                row.setSourceBugId(sourceBugId);
                row.setActionId(actionId);
                row.setActor(asStr(firstNonNull(item.get("actor"), item.get("actorName"),
                        item.get("account"), item.get("realname"))));
                String actionCode = asStr(item.get("action"));
                row.setAction(actionCode);
                row.setActionName(actionName(actionCode, item.get("actionName")));
                row.setActionDate(asDateTime(firstNonNull(item.get("date"), item.get("actionDate"), item.get("addedDate"))));
                String comment = rich(firstNonNull(item.get("comment"), item.get("commentHtml")), conn);
                String desc = rich(firstNonNull(item.get("desc"), item.get("descHtml"), item.get("text")), conn);
                row.setComment(comment);
                row.setDescHtml(desc);
                row.setHistoryJson(toJson(item.get("history")));

                BugHistory old = historyMapper.selectOne(Wrappers.<BugHistory>lambdaQuery()
                        .eq(BugHistory::getSourceBugId, sourceBugId)
                        .eq(BugHistory::getActionId, actionId)
                        .last("limit 1"));
                if (old == null) {
                    row.setCreatedAt(LocalDateTime.now());
                    historyMapper.insert(row);
                } else {
                    row.setId(old.getId());
                    historyMapper.updateById(row);
                }
                changed++;
            } catch (Exception e) {
                log.warn("解析禅道历史记录失败 bugId={} actionId={}: {}",
                        sourceBugId, item.get("id"), e.getMessage());
            }
        }
        return changed;
    }

    /** 兼容 {data:{actions:[...]}} / {actions:[...]} / {data:{bug:{actions:[...]}}} / Map 形态 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractActions(Map<String, Object> view) {
        if (view == null) return List.of();
        Map<String, Object> root = asMapDeep(view.get("data"));
        if (root == null) root = asMapDeep(view.get("result"));
        if (root == null) root = view;
        Object actions = firstNonNull(root.get("actions"), root.get("action"),
                nestedActions(root.get("bug")), nestedActions(root.get("data")),
                nestedActions(view.get("bug")), root.get("historyActions"));
        if (actions == null) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        if (actions instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) result.add((Map<String, Object>) m);
            }
        } else if (actions instanceof Map<?, ?> map) {
            Object inner = map.get("action");
            if (inner instanceof List<?> list) {
                for (Object o : list) {
                    if (o instanceof Map<?, ?> m) result.add((Map<String, Object>) m);
                }
            } else {
                for (Object o : map.values()) {
                    if (o instanceof Map<?, ?> m) result.add((Map<String, Object>) m);
                }
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Object nestedActions(Object bug) {
        return bug instanceof Map<?, ?> m ? ((Map<String, Object>) m).get("actions") : null;
    }

    /** 禅道老版 session JSON 的 data 可能被二次编码成 JSON 字符串，逐层解包 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> asMapDeep(Object value) {
        Object cur = value;
        for (int i = 0; i < 3 && cur != null; i++) {
            if (cur instanceof Map<?, ?> map) return (Map<String, Object>) map;
            if (cur instanceof String text && !text.isBlank()) {
                try {
                    cur = objectMapper.readValue(text, Object.class);
                } catch (Exception e) {
                    return null;
                }
            } else {
                return null;
            }
        }
        return null;
    }

    private Object firstNonNull(Object... values) {
        for (Object v : values) {
            if (v != null) return v;
        }
        return null;
    }

    private String rich(Object value, ZentaoConnection conn) {
        String html = sanitizer.rich(asStr(value));
        return html == null ? null : imageService.localizeImages(html, conn);
    }

    private String toJson(Object value) {
        if (value == null) return null;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private String actionName(String code, Object provided) {
        String p = asStr(provided);
        if (p != null && !p.isBlank()) return p;
        if (code == null) return null;
        return switch (code.toLowerCase()) {
            case "opened" -> "创建";
            case "assigned" -> "指派";
            case "resolved" -> "解决";
            case "closed" -> "关闭";
            case "reopened" -> "重新打开";
            case "activated" -> "激活";
            case "confirmed" -> "确认";
            case "commented" -> "备注";
            case "edited" -> "编辑";
            case "reviewed" -> "评审";
            case "tostory", "totask" -> "转需求/任务";
            default -> code;
        };
    }

    private String asStr(Object v) {
        if (v == null) return null;
        if (v instanceof Map<?, ?> map) {
            Object realname = map.get("realname");
            if (realname != null && !String.valueOf(realname).isBlank()) return String.valueOf(realname);
            Object account = map.get("account");
            return account == null ? null : String.valueOf(account);
        }
        String s = String.valueOf(v);
        return s.isBlank() ? null : s;
    }

    private Long asLong(Object v) {
        if (v == null) return null;
        try {
            return Long.valueOf(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDateTime asDateTime(Object v) {
        String s = asStr(v);
        if (s == null || s.isBlank() || s.startsWith("0000-00-00")) return null;
        try {
            return java.time.OffsetDateTime.parse(s, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime();
        } catch (Exception ignored) {
            // 尝试下一种格式
        }
        for (DateTimeFormatter f : new DateTimeFormatter[]{
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME}) {
            try {
                return LocalDateTime.parse(s, f);
            } catch (Exception ignored) {
                // 尝试下一种格式
            }
        }
        return null;
    }
}
