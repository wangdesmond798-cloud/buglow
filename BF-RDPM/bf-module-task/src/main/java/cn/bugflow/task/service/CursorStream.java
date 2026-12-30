package cn.bugflow.task.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 解析 Cursor 的 stream-json 输出：过程事件转成执行步骤，
 * 最终只把结果事件交回调用方，保持与 --output-format json 相同的格式。
 */
public class CursorStream {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> EVENTS = Set.of("system", "user", "assistant", "thinking", "tool_call",
            "interaction_query", "connection", "retry");

    private final Consumer<String> onStep;
    private final String workspace;
    private final StringBuilder plain = new StringBuilder();
    private final StringBuilder assistant = new StringBuilder();
    private final Set<String> edited = new LinkedHashSet<>();
    private String result;

    public CursorStream(String workspace, Consumer<String> onStep) {
        String w = workspace == null ? "" : workspace.replace('\\', '/');
        this.workspace = w.endsWith("/") ? w : w + "/";
        this.onStep = onStep;
    }

    public List<String> editedFiles() {
        return new ArrayList<>(edited);
    }

    public void accept(String line) {
        String t = line.trim();
        JsonNode n = null;
        if (t.startsWith("{")) {
            try {
                n = MAPPER.readTree(t);
            } catch (Exception ignored) {
                // 按普通文本处理
            }
        }
        String type = n == null ? "" : n.path("type").asText("");
        if ("result".equals(type)) {
            result = t;
            return;
        }
        if (!EVENTS.contains(type)) {
            if (plain.length() < 200_000) {
                plain.append(line).append('\n');
            }
            if (n == null && StringUtils.hasText(t)) {
                emit(t);
            }
            return;
        }
        switch (type) {
            case "system" -> {
                if ("init".equals(n.path("subtype").asText())) {
                    String model = n.path("model").asText("");
                    emit("AI 已启动" + (model.isBlank() ? "" : "（" + model + "）"));
                }
            }
            case "assistant" -> {
                String text = text(n);
                if (StringUtils.hasText(text)) {
                    assistant.append(text).append('\n');
                    if (assistant.length() > 8000) {
                        assistant.delete(0, assistant.length() - 6000);
                    }
                    emit(clip(text, 240));
                }
            }
            case "tool_call" -> {
                if ("started".equals(n.path("subtype").asText())) {
                    tool(n.path("tool_call"));
                }
            }
            case "connection", "retry" -> emit("连接中断，正在重连");
            default -> { }
        }
    }

    /** 有结果事件时只返回该事件；否则返回错误文本，供调用方识别失败原因 */
    public String output() {
        if (result != null) {
            return result;
        }
        String p = plain.toString();
        return assistant.isEmpty() ? p : p + assistant;
    }

    private void tool(JsonNode call) {
        Iterator<Map.Entry<String, JsonNode>> it = call.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            if (!e.getKey().endsWith("ToolCall")) {
                continue;
            }
            String kind = e.getKey().substring(0, e.getKey().length() - 8).toLowerCase(Locale.ROOT);
            JsonNode args = e.getValue().path("args");
            String path = rel(first(args, "path", "filePath", "file_path", "targetDirectory"));
            switch (kind) {
                case "read" -> emit("读取 " + path);
                case "edit", "write" -> {
                    if (!path.isEmpty()) edited.add(path);
                    emit("修改 " + path);
                }
                case "delete" -> {
                    if (!path.isEmpty()) edited.add(path);
                    emit("删除 " + path);
                }
                case "grep" -> emit("搜索 " + clip(first(args, "pattern"), 120));
                case "glob" -> emit("查找文件 " + clip(first(args, "pattern", "globPattern"), 120));
                case "ls" -> emit("查看目录 " + path);
                case "shell" -> emit("执行命令 " + clip(first(args, "command"), 160));
                case "task" -> emit("启动子任务 " + clip(first(args, "description"), 120));
                case "updatetodos", "readtodos", "await" -> { }
                default -> emit("调用工具 " + kind);
            }
            return;
        }
    }

    private String rel(String path) {
        String p = path.replace('\\', '/');
        return p.regionMatches(true, 0, workspace, 0, workspace.length()) ? p.substring(workspace.length()) : p;
    }

    private void emit(String s) {
        try {
            onStep.accept(s);
        } catch (RuntimeException ignored) {
            // 步骤展示失败不影响执行
        }
    }

    private static String text(JsonNode n) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode c : n.path("message").path("content")) {
            sb.append(c.path("text").asText(""));
        }
        return sb.toString().trim();
    }

    private static String first(JsonNode n, String... names) {
        for (String name : names) {
            String v = n.path(name).asText("");
            if (!v.isBlank()) {
                return v;
            }
        }
        return "";
    }

    private static String clip(String s, int max) {
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }
}
