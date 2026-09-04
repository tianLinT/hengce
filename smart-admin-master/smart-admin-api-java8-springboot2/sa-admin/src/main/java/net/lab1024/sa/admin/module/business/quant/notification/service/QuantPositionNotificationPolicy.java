package net.lab1024.sa.admin.module.business.quant.notification.service;

import lombok.AllArgsConstructor;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayDecisionVO;
import org.apache.commons.lang3.StringUtils;

/** 将盘中决策映射为需要发给持仓用户的通知事件。 */
public final class QuantPositionNotificationPolicy {

    private QuantPositionNotificationPolicy() {
    }

    public static Event classify(QuantIntradayDecisionVO decision) {
        if (decision == null || decision.isStale()) return null;
        String action = decision.getAction();
        if ("BUY_PROBE".equals(action)) {
            return decision.isTradeReferenceAllowed() ? new Event(action, "试探加仓提醒", "NOTICE") : null;
        }
        if ("ADD_POSITION".equals(action)) {
            return decision.isTradeReferenceAllowed() ? new Event(action, "加仓提醒", "MEDIUM") : null;
        }
        if ("REDUCE_POSITION".equals(action)) return new Event(action, "减仓提醒", "HIGH");
        if ("SELL_EXIT".equals(action)) return new Event(action, "退出提醒", "HIGH");
        if ("STOP_LOSS".equals(action)) return new Event(action, "止损风险预警", "CRITICAL");
        return null;
    }


    /**
     * 自选股提醒只用于“未持仓观察标的”的低频买入观察，不推送减仓、退出、止损等持仓动作。
     */
    public static Event classifyWatchlist(QuantIntradayDecisionVO decision) {
        Event event = classify(decision);
        if (event == null) return null;
        if ("BUY_PROBE".equals(event.getType())) return new Event(event.getType(), "自选试探观察", event.getSeverity());
        if ("ADD_POSITION".equals(event.getType())) return new Event(event.getType(), "自选加仓观察", event.getSeverity());
        return null;
    }

    /** 正式候选与自选一样只推送买入观察，不产生无持仓的卖出类提醒。 */
    public static Event classifyCandidate(QuantIntradayDecisionVO decision) {
        Event event = classify(decision);
        if (event == null) return null;
        if ("BUY_PROBE".equals(event.getType())) return new Event(event.getType(), "候选试探观察", event.getSeverity());
        if ("ADD_POSITION".equals(event.getType())) return new Event(event.getType(), "候选加仓观察", event.getSeverity());
        return null;
    }

    public static String displayLabel(Event event, QuantIntradayDecisionVO decision) {
        return StringUtils.defaultIfBlank(decision.getActionLabel(), event.getLabel());
    }

    /**
     * 同一标的同一动作当天只通知一次；仅当风险等级比上次更高时允许再次通知。
     * PENDING/FAILED由原通知记录负责发送或重试，不再创建新记录。
     */
    public static boolean suppressDailyRepeat(String latestAction, String latestStatus, String latestSeverity,
            String currentAction, String currentSeverity) {
        if (!StringUtils.equals(latestAction, currentAction)) return false;
        if (!"SENT".equals(latestStatus)) return true;
        return severityRank(currentSeverity) <= severityRank(latestSeverity);
    }

    private static int severityRank(String severity) {
        if ("CRITICAL".equals(severity)) return 4;
        if ("HIGH".equals(severity)) return 3;
        if ("MEDIUM".equals(severity)) return 2;
        if ("NOTICE".equals(severity)) return 1;
        return 0;
    }

    @Data
    @AllArgsConstructor
    public static class Event {
        private String type;
        private String label;
        private String severity;
    }
}
