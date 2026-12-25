package cn.bugflow.task.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从缺陷标题解析业务模块路径，并做标题关键词匹配。
 * 禅道标题常见格式：【一级模块--二级模块--三级模块】具体问题描述，
 * 分隔符可能是 "-" 或 "--"，本工具统一按一个或多个短横线拆层级。
 */
public final class BugTitleModule {

    private static final Pattern BRACKET_PATH = Pattern.compile("^\\s*【([^】]+)】");
    private static final Pattern LEVEL_SPLIT = Pattern.compile("\\s*-+\\s*");
    private static final Pattern KEYWORD_SPLIT = Pattern.compile("[\\r\\n,，;；、|]+");

    private BugTitleModule() {
    }

    /** 提取标题中的【业务模块路径】，没有则返回空串 */
    public static String extractPath(String title) {
        if (title == null) {
            return "";
        }
        Matcher matcher = BRACKET_PATH.matcher(title);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    /**
     * 按层级取业务模块分组名。
     * @param level 0=完整路径；1/2/3=取前 N 级（用 " / " 连接）
     */
    public static String groupOf(String title, int level) {
        String path = extractPath(title);
        if (path.isEmpty()) {
            return "";
        }
        String[] parts = LEVEL_SPLIT.split(path);
        List<String> cleaned = new ArrayList<>();
        for (String part : parts) {
            String p = part.trim();
            if (!p.isEmpty()) {
                cleaned.add(p);
            }
        }
        if (cleaned.isEmpty()) {
            return "";
        }
        int take = level <= 0 ? cleaned.size() : Math.min(level, cleaned.size());
        return String.join(" / ", cleaned.subList(0, take));
    }

    /**
     * 标题关键词匹配。
     * 多个关键词用逗号/分号/换行分隔；任一正向词命中即入选；"!" 前缀表示排除；
     * 仅给排除词时默认全部入选再排除。大小写不敏感。
     */
    public static boolean matches(String title, String keywords) {
        if (keywords == null || keywords.trim().isEmpty()) {
            return true;
        }
        String hay = title == null ? "" : title.toLowerCase(Locale.ROOT);
        List<String> includes = new ArrayList<>();
        List<String> excludes = new ArrayList<>();
        for (String raw : KEYWORD_SPLIT.split(keywords)) {
            String word = raw.trim();
            if (word.isEmpty()) {
                continue;
            }
            if (word.startsWith("!") || word.startsWith("！")) {
                String ex = word.substring(1).trim();
                if (!ex.isEmpty()) {
                    excludes.add(ex.toLowerCase(Locale.ROOT));
                }
            } else {
                includes.add(word.toLowerCase(Locale.ROOT));
            }
        }
        for (String ex : excludes) {
            if (hay.contains(ex)) {
                return false;
            }
        }
        if (includes.isEmpty()) {
            return true;
        }
        for (String inc : includes) {
            if (hay.contains(inc)) {
                return true;
            }
        }
        return false;
    }

    /** 从一批标题中提取业务模块分组名（去重、按首次出现排序） */
    public static List<String> distinctGroups(List<String> titles, int level) {
        List<String> groups = new ArrayList<>();
        for (String title : titles) {
            String g = groupOf(title, level);
            if (!g.isEmpty() && !groups.contains(g)) {
                groups.add(g);
            }
        }
        return groups;
    }

    /** 把关键词按分隔符拆成列表，保留排除标记 */
    public static List<String> parseKeywords(String keywords) {
        if (keywords == null || keywords.trim().isEmpty()) {
            return new ArrayList<>();
        }
        List<String> result = new ArrayList<>();
        for (String raw : Arrays.asList(KEYWORD_SPLIT.split(keywords))) {
            String word = raw.trim();
            if (!word.isEmpty() && !result.contains(word)) {
                result.add(word);
            }
        }
        return result;
    }
}
