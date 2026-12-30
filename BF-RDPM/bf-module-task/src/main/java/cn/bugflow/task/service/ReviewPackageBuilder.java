package cn.bugflow.task.service;

import cn.bugflow.task.dto.ReviewPackage;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 从 AI 的修复说明、变更文件和验收标准整理出变更包 */
public final class ReviewPackageBuilder {

    private static final Pattern BULLET = Pattern.compile("^(?:[-*•·]\\s*|\\d{1,2}[.、)）]\\s*|[（(]\\d{1,2}[)）]\\s*)");
    private static final Pattern HEADING = Pattern.compile(
            "^[\\s#>*【\\[「]*?(修改说明|修改内容|修改|变更文件|改动文件|验证建议|测试建议|风险点|风险)[\\s*】\\]」]*(?:[:：][\\s*]*(.*))?$");
    private static final Pattern PATH = Pattern.compile(
            "[\\w./\\\\@-]*[\\w-]\\.(?:java|kt|vue|tsx|ts|jsx|js|xml|yml|yaml|sql|json|css|scss|less|html|jsp|ftl|properties|py|go|cs|cshtml|aspx|ascx|php|rb|sh|bat|md|gradle|toml|ini|conf)\\b");
    private static final Pattern REWORK_MARK = Pattern.compile("(?:^|;\\s*)返工任务：上一轮任务 #\\d+(?:;\\s*返工原因：)?");
    private static final Pattern RISK_HINT = Pattern.compile("风险|注意|未验证|无法验证|未能|没有验证|未测试|临时|副作用|影响范围|需手动|需要手动|手动执行");

    private ReviewPackageBuilder() {
    }

    public static ReviewPackage build(String title, String summary, String changedFiles, boolean succeeded,
                                      String acceptance, Collection<String> checked) {
        String text = summary == null ? "" : summary.trim();
        Map<String, String> sections = sections(text);
        ReviewPackage p = new ReviewPackage();

        List<String> files = parseFiles(changedFiles);
        p.setFilesSource("result");
        if (files.isEmpty()) {
            files = extractPaths(sections.getOrDefault("files", text));
            p.setFilesSource(files.isEmpty() ? "none" : "summary");
        }
        p.setFiles(files.size() > 100 ? new ArrayList<>(files.subList(0, 100)) : files);

        String body = sections.getOrDefault("change", text);
        if (!StringUtils.hasText(body)) {
            body = StringUtils.hasText(text) ? text
                    : (files.isEmpty() ? "本轮没有变更说明" : "本轮改动了 " + files.size() + " 个文件");
        }
        p.setSummary(body);

        p.setRisks(risks(p, text, sections.get("risk"), succeeded));
        p.setTestPoints(testPoints(title, files, sections.get("test")));

        List<String> items = acceptanceItems(acceptance);
        if (items.isEmpty()) {
            items = List.of("按缺陷复现步骤验证，问题不再出现", "已查看本轮代码改动，确认没有无关修改");
        }
        for (int i = 0; i < items.size(); i++) {
            ReviewPackage.Check c = new ReviewPackage.Check();
            c.setId("c" + (i + 1));
            c.setText(items.get(i));
            c.setChecked(checked != null && checked.contains(c.getId()));
            p.getChecks().add(c);
        }
        return p;
    }

    /** 去掉返工标记，只保留用户填写的验收标准 */
    static String userAcceptance(String acceptance) {
        if (!StringUtils.hasText(acceptance)) {
            return "";
        }
        Matcher m = REWORK_MARK.matcher(acceptance);
        return (m.find() ? acceptance.substring(0, m.start()) : acceptance).trim();
    }

    static String lastReworkReason(String acceptance) {
        if (!StringUtils.hasText(acceptance)) {
            return null;
        }
        Matcher m = REWORK_MARK.matcher(acceptance);
        int end = -1;
        while (m.find()) {
            end = m.end();
        }
        if (end < 0) {
            return null;
        }
        String reason = acceptance.substring(end).trim();
        return reason.isEmpty() ? null : reason;
    }

    static List<String> acceptanceItems(String acceptance) {
        Set<String> items = new LinkedHashSet<>();
        for (String part : userAcceptance(acceptance).split("[;；\\r\\n]+")) {
            String t = BULLET.matcher(part.trim()).replaceFirst("").trim();
            if (!t.isEmpty()) {
                items.add(t);
            }
        }
        String reason = lastReworkReason(acceptance);
        if (reason != null) {
            items.add("已处理本轮返工意见：" + reason);
        }
        return new ArrayList<>(items);
    }

    /** 拆出「修改」「变更文件」「验证建议」等段落 */
    static Map<String, String> sections(String text) {
        Map<String, StringBuilder> buf = new HashMap<>();
        String current = null;
        for (String line : text.split("\\R")) {
            Matcher m = HEADING.matcher(line.trim());
            if (m.matches()) {
                String h = m.group(1);
                current = h.contains("文件") ? "files" : h.contains("建议") ? "test" : h.startsWith("风险") ? "risk" : "change";
                StringBuilder sb = buf.computeIfAbsent(current, k -> new StringBuilder());
                if (StringUtils.hasText(m.group(2))) {
                    sb.append(m.group(2).trim()).append('\n');
                }
            } else if (current != null) {
                buf.get(current).append(line).append('\n');
            }
        }
        Map<String, String> out = new HashMap<>();
        buf.forEach((k, v) -> {
            if (StringUtils.hasText(v.toString())) {
                out.put(k, v.toString().trim());
            }
        });
        return out;
    }

    static List<String> parseFiles(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (!StringUtils.hasText(raw)) {
            return new ArrayList<>();
        }
        String s = raw.trim();
        if (s.startsWith("[") && s.endsWith("]")) {
            s = s.substring(1, s.length() - 1);
        }
        for (String part : s.split("[\\r\\n,;]+")) {
            String t = part.trim().replaceFirst("^(?:[MADRCUT?!]{1,2})\\s+", "");
            int arrow = t.indexOf(" -> ");
            if (arrow > 0) {
                t = t.substring(arrow + 4);
            }
            t = t.replaceAll("^[\"'`]+|[\"'`]+$", "").replace('\\', '/').trim();
            if (t.length() > 1 && !t.startsWith("...")) {
                out.add(t);
            }
        }
        return new ArrayList<>(out);
    }

    private static List<String> extractPaths(String text) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = PATH.matcher(text);
        while (m.find() && out.size() < 20) {
            String p = m.group().replace('\\', '/');
            if (!p.contains("node_modules/") && !p.startsWith("//")) {
                out.add(p);
            }
        }
        return new ArrayList<>(out);
    }

    private static List<String> lines(String block, int max) {
        List<String> out = new ArrayList<>();
        if (block == null) {
            return out;
        }
        for (String line : block.split("\\R")) {
            String t = BULLET.matcher(line.trim()).replaceFirst("").trim();
            if (t.length() > 1 && !t.startsWith("```") && !t.matches("[-*_\\s]+")) {
                out.add(t);
                if (out.size() >= max) {
                    break;
                }
            }
        }
        return out;
    }

    private static List<String> risks(ReviewPackage p, String text, String riskBlock, boolean succeeded) {
        List<String> files = p.getFiles();
        Set<String> r = new LinkedHashSet<>();
        if (!succeeded) {
            r.add("本轮执行未成功，改动可能不完整");
        }
        if ("none".equals(p.getFilesSource())) {
            r.add("没有识别到变更文件，请到工作副本确认是否有实际改动");
        } else if ("summary".equals(p.getFilesSource())) {
            r.add("变更文件是从 AI 说明中提取的，可能不完整，请对照工作副本核对");
        }
        r.addAll(lines(riskBlock, 4));
        for (String line : lines(text, 80)) {
            if (r.size() >= 6) {
                break;
            }
            if (RISK_HINT.matcher(line).find()) {
                r.add(line.length() > 200 ? line.substring(0, 200) + "…" : line);
            }
        }
        if (any(files, ".sql", "migration", "schema", "mapper")) {
            r.add("涉及数据库脚本或数据访问，请确认数据兼容和查询性能");
        }
        if (any(files, "application.yml", "application.properties", "application-", ".env", "web.config", "pom.xml", "package.json")) {
            r.add("涉及配置或依赖文件，请确认各环境配置和依赖变化");
        }
        if (any(files, "auth", "permission", "security", "login")) {
            r.add("涉及登录或权限相关文件，请用不同角色验证");
        }
        if (any(files, "common", "utils", "util/", "shared", "base")) {
            r.add("涉及公共代码，请检查其他引用处");
        }
        if (files.size() > 15) {
            r.add("改动文件较多（" + files.size() + " 个），建议按模块检查");
        }
        if (r.isEmpty()) {
            r.add("未发现明显风险，仍请按验收项逐条确认");
        }
        return new ArrayList<>(r);
    }

    private static List<String> testPoints(String title, List<String> files, String block) {
        Set<String> t = new LinkedHashSet<>(lines(block, 8));
        if (t.isEmpty()) {
            t.add("按复现步骤重新操作一遍" + (StringUtils.hasText(title) ? "：" + title.trim() : ""));
            if (any(files, ".vue", ".tsx", ".jsx", ".html", ".jsp", ".css", ".scss", ".aspx", ".cshtml")) {
                t.add("打开相关页面，检查布局和交互");
            }
            if (any(files, "controller", "/api/", "service")) {
                t.add("触发相关接口，检查返回结果和异常分支");
            }
            if (any(files, "mapper", "repository", "dao", ".sql")) {
                t.add("核对数据库中读写的数据");
            }
        }
        t.add("回归同一模块的相关功能");
        return new ArrayList<>(t);
    }

    private static boolean any(List<String> files, String... keys) {
        for (String f : files) {
            String l = f.toLowerCase(Locale.ROOT);
            for (String k : keys) {
                if (l.contains(k)) {
                    return true;
                }
            }
        }
        return false;
    }
}
