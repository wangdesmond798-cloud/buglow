package cn.bugflow.bug.service;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 禅道富文本白名单清洗：保留加粗/斜体/下划线/段落/列表/颜色等展示格式，
 * 滤除脚本、事件属性与危险协议，避免 v-html 渲染带来 XSS 风险。
 * 图片标签先占位保护，后续由 ZentaoImageService 本地化 src。
 */
@Component
public class ZentaoHtmlSanitizer {

    private static final Set<String> ALLOWED = Set.of(
            "strong", "b", "em", "i", "u", "s", "strike", "del", "ins", "mark",
            "p", "br", "div", "span", "ul", "ol", "li", "blockquote", "pre", "code",
            "h1", "h2", "h3", "h4", "h5", "h6", "a", "sub", "sup", "hr",
            "table", "thead", "tbody", "tr", "td", "th", "img");

    private static final Set<String> BLOCK_END = Set.of(
            "p", "div", "li", "ul", "ol", "blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6",
            "tr", "table", "hr");

    private static final Set<String> ALLOWED_ATTRS = Set.of(
            "src", "alt", "title", "href", "style", "class", "width", "height", "colspan", "rowspan");

    private static final Pattern IMG_TAG = Pattern.compile("<img\\b[^>]*/?>", Pattern.CASE_INSENSITIVE);
    private static final Pattern DANGEROUS_BLOCK = Pattern.compile(
            "<(script|style|iframe|object|embed|form|svg|math)\\b[^>]*>.*?</\\1\\s*>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ANY_TAG = Pattern.compile("<\\s*(/?)\\s*([a-zA-Z][a-zA-Z0-9-]*)([^>]*)>", Pattern.DOTALL);
    private static final Pattern ATTR = Pattern.compile(
            "\\s*([a-zA-Z_:][a-zA-Z0-9_:.-]*)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)");
    private static final Pattern SAFE_STYLE_PROP = Pattern.compile(
            "(?:^|;)\\s*(font-weight|font-style|font-size|color|background-color|text-align|text-decoration|"
                    + "width|height|max-width|margin(?:-left|-right|-top|-bottom)?|padding(?:-left|-right|-top|-bottom)?|"
                    + "border|border-radius|vertical-align|line-height)\\s*:\\s*([^;]+)",
            Pattern.CASE_INSENSITIVE);

    /** 清洗禅道 steps / description / 历史评论，保留安全富文本格式 */
    public String rich(String html) {
        if (html == null || html.isBlank()) return html;
        String text = html.replace("\u00a0", " ");

        // 1. 保护 img 标签（含 setImageSize 等 onload 属性，后面统一清理）
        List<String> imgs = new ArrayList<>();
        Matcher im = IMG_TAG.matcher(text);
        StringBuffer guarded = new StringBuffer();
        while (im.find()) {
            imgs.add(im.group());
            im.appendReplacement(guarded, "@@BFIMG" + (imgs.size() - 1) + "@@");
        }
        im.appendTail(guarded);
        text = guarded.toString();

        // 2. 删除危险整块内容
        text = DANGEROUS_BLOCK.matcher(text).replaceAll("");

        // 3. 白名单过滤标签与属性
        StringBuffer out = new StringBuffer();
        Matcher tag = ANY_TAG.matcher(text);
        while (tag.find()) {
            String closing = tag.group(1);
            String name = tag.group(2).toLowerCase(Locale.ROOT);
            String attrs = tag.group(3);
            String replacement;
            if (!ALLOWED.contains(name)) {
                replacement = "/".equals(closing) && BLOCK_END.contains(name) ? "\n" : "";
            } else if ("img".equals(name) && "/".equals(closing)) {
                replacement = "";
            } else if ("img".equals(name) || "/".equals(closing)) {
                replacement = tag.group();
            } else if ("br".equals(name)) {
                replacement = "<br/>";
            } else {
                replacement = "<" + name + cleanAttrs(attrs) + ">";
            }
            tag.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        tag.appendTail(out);
        text = out.toString();

        // 4. 还原纯文本换行与实体
        text = text.replaceAll("<br\\s*/?>", "\n")
                .replace("&nbsp;", " ")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&amp;", "&")
                .replaceAll("\n{3,}", "\n\n")
                .trim();

        // 5. 还原图片并清理其事件属性
        for (int i = 0; i < imgs.size(); i++) {
            text = text.replace("@@BFIMG" + i + "@@", cleanImg(imgs.get(i)));
        }
        return text;
    }

    private String cleanAttrs(String attrs) {
        Matcher m = ATTR.matcher(attrs);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String name = m.group(1).toLowerCase(Locale.ROOT);
            String value = stripQuotes(m.group(2));
            if (!ALLOWED_ATTRS.contains(name) || isDangerousValue(value)) {
                m.appendReplacement(out, "");
                continue;
            }
            if ("style".equals(name)) {
                value = safeStyle(value);
                if (value.isEmpty()) {
                    m.appendReplacement(out, "");
                    continue;
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement(" " + name + "=\"" + escapeAttr(value) + "\""));
        }
        m.appendTail(out);
        return out.toString();
    }

    private String cleanImg(String tag) {
        Matcher m = ATTR.matcher(tag);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String name = m.group(1).toLowerCase(Locale.ROOT);
            String value = stripQuotes(m.group(2));
            if (!ALLOWED_ATTRS.contains(name) || isDangerousValue(value) || "style".equals(name)) {
                m.appendReplacement(out, "");
                continue;
            }
            m.appendReplacement(out, Matcher.quoteReplacement(" " + name + "=\"" + escapeAttr(value) + "\""));
        }
        m.appendTail(out);
        return out.toString().trim();
    }

    private boolean isDangerousValue(String value) {
        String lower = value.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        return lower.contains("javascript:") || lower.contains("vbscript:")
                || lower.contains("expression(") || lower.contains("url(") || lower.contains("data:text/html");
    }

    private String safeStyle(String style) {
        Matcher m = SAFE_STYLE_PROP.matcher(style);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = m.group(2).trim();
            if (isDangerousValue(value)) continue;
            if (out.length() > 0) out.append("; ");
            out.append(m.group(1).toLowerCase(Locale.ROOT)).append(": ").append(value);
        }
        return out.toString();
    }

    private String stripQuotes(String v) {
        if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\""))
                || (v.startsWith("'") && v.endsWith("'")))) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    private String escapeAttr(String v) {
        return v.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
