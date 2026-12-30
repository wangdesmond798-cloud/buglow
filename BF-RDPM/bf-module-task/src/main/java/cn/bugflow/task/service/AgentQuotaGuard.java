package cn.bugflow.task.service;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Agent 额度/积分耗尽检测与冷却切换。
 * <p>
 * Orca 统筹模式下，候选池中的每个 Agent 都可能因订阅额度、积分、限流或登录态问题暂时不可用。
 * 本类负责：
 * <ol>
 *   <li>从 Agent 无头 CLI 输出中识别额度/积分/限流耗尽特征；</li>
 *   <li>把命中的 Agent 加入冷却名单（默认 30 分钟，可由 ORCA_AGENT_COOLDOWN_MINUTES 调整）；</li>
 *   <li>选型时过滤冷却中的 Agent，并在执行失败后按候选池顺序给出下一个可用 Agent。</li>
 * </ol>
 * 冷却状态仅保存在当前后端进程内存中，重启后端即恢复，不污染数据库配置。
 */
@Component
public class AgentQuotaGuard {

    private static final long DEFAULT_COOLDOWN_MINUTES = 30;
    private final Map<String, Long> coolingUntil = new ConcurrentHashMap<>();

    /** 额度/积分/订阅/限流类错误特征；命中任一项即视为该 Agent 当前不可用 */
    private static final String[] MARKERS = {
            "usage limit", "rate limit", "quota", "credit", "billing",
            "insufficient", "spend limit", "budget limit", "subscription",
            "payment required", "upgrade your plan", "premium required",
            "too many requests", "resource_exhausted", "exceeded your",
            "out of usage", "out of credits", "actionrequirederror",
            "429", "402",
            "额度", "积分", "余额", "欠费", "订阅", "限额", "限流", "次数已用尽", "已达上限"
    };

    public static boolean isQuotaExhausted(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        if (FixGate.isQuotaExhausted(text)) {
            return true;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String marker : MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /** 标记 Agent 额度耗尽，进入冷却；冷却时长取 ORCA_AGENT_COOLDOWN_MINUTES（默认 30 分钟） */
    public void markExhausted(String agent) {
        if (!StringUtils.hasText(agent)) {
            return;
        }
        long minutes = DEFAULT_COOLDOWN_MINUTES;
        try {
            String env = System.getenv("ORCA_AGENT_COOLDOWN_MINUTES");
            if (StringUtils.hasText(env)) {
                long parsed = Long.parseLong(env.trim());
                if (parsed > 0) minutes = parsed;
            }
        } catch (Exception ignored) {
            // 环境变量非法时沿用默认冷却时长
        }
        coolingUntil.put(normalize(agent), System.currentTimeMillis() + minutes * 60_000L);
    }

    /** 冷却中返回 true */
    public boolean isCooling(String agent) {
        if (!StringUtils.hasText(agent)) {
            return false;
        }
        Long until = coolingUntil.get(normalize(agent));
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until) {
            coolingUntil.remove(normalize(agent));
            return false;
        }
        return true;
    }

    /** 剩余冷却秒数；不在冷却中返回 0 */
    public long remainingSeconds(String agent) {
        if (!StringUtils.hasText(agent)) {
            return 0;
        }
        Long until = coolingUntil.get(normalize(agent));
        if (until == null) {
            return 0;
        }
        long left = (until - System.currentTimeMillis()) / 1000L;
        if (left <= 0) {
            coolingUntil.remove(normalize(agent));
            return 0;
        }
        return left;
    }

    /** 从候选池中过滤掉冷却中的 Agent，保持原有优先级顺序 */
    public List<String> available(List<String> pool) {
        List<String> result = new ArrayList<>();
        if (pool == null) {
            return result;
        }
        for (String agent : pool) {
            if (StringUtils.hasText(agent) && !isCooling(agent) && !result.contains(normalize(agent))) {
                result.add(normalize(agent));
            }
        }
        return result;
    }

    /** 指定 Agent 失败后，返回候选池中下一个可用 Agent；无可用返回 null */
    public String nextAvailable(String failed, List<String> pool) {
        if (pool == null) {
            return null;
        }
        String failedKey = normalize(failed);
        boolean passedFailed = !StringUtils.hasText(failedKey);
        for (String agent : pool) {
            if (!StringUtils.hasText(agent)) continue;
            String key = normalize(agent);
            if (!passedFailed) {
                if (key.equals(failedKey)) {
                    passedFailed = true;
                }
                continue;
            }
            if (!isCooling(key)) {
                return key;
            }
        }
        return null;
    }

    /** 手动解除冷却（用于 Agent 恢复后无需重启后端） */
    public void reset(String agent) {
        if (StringUtils.hasText(agent)) {
            coolingUntil.remove(normalize(agent));
        }
    }

    private static String normalize(String agent) {
        return agent.trim().toLowerCase(Locale.ROOT);
    }
}
