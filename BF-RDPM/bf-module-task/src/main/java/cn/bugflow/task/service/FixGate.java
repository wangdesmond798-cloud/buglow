package cn.bugflow.task.service;

import cn.bugflow.bug.entity.Bug;
import cn.bugflow.framework.common.BizException;

import java.util.Locale;
import java.util.Map;

/** 修复准入：本地已确认修复或解决的缺陷不能再次发起修复 */
public final class FixGate {

    private static final Map<String, String> DONE = Map.of(
            "FIXED", "已修复（复核通过）",
            "RESOLVED", "已解决（本地）",
            "AI_RESOLVED", "本地 AI 已解决");

    private FixGate() {
    }

    public static boolean isDone(Bug bug) {
        return bug != null && bug.getFixStatus() != null && DONE.containsKey(bug.getFixStatus());
    }

    /** 不可修复时返回原因，可修复时返回 null */
    public static String blockReason(Bug bug) {
        if (!isDone(bug)) {
            return null;
        }
        return "该缺陷" + DONE.get(bug.getFixStatus()) + "，不能重复修复；如需再次修复，请先在缺陷清单中「重新打开」";
    }

    public static void check(Bug bug) {
        String reason = blockReason(bug);
        if (reason != null) {
            throw new BizException(409, reason);
        }
    }

    /** 批量排序权重，越小越先执行；未知优先级排在最后 */
    public static int priorityRank(Bug bug) {
        String p = bug == null || bug.getPriority() == null ? "" : bug.getPriority().trim().toUpperCase(Locale.ROOT);
        return switch (p) {
            case "紧急", "最高", "P0" -> 0;
            case "高", "1", "P1", "HIGH" -> 1;
            case "中", "2", "P2", "MEDIUM" -> 2;
            case "低", "3", "P3", "LOW" -> 3;
            case "4", "最低", "P4" -> 4;
            default -> 9;
        };
    }

    /** Cursor 额度用尽类错误，重试没有意义 */
    public static boolean isQuotaExhausted(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String s = text.toLowerCase(Locale.ROOT);
        return s.contains("usage limit") || s.contains("resource_exhausted") || s.contains("quota exceeded")
                || s.contains("exceeded your") || s.contains("insufficient_quota") || s.contains("out of usage")
                || s.contains("out of credits") || s.contains("spend limit") || s.contains("rate limit")
                || s.contains("credit") || s.contains("billing") || s.contains("payment required")
                || s.contains("too many requests") || s.contains("额度已用尽") || s.contains("额度不足")
                || s.contains("积分") || s.contains("余额不足")
                || (s.contains("actionrequirederror") && (s.contains("premium") || s.contains("upgrade")));
    }
}
