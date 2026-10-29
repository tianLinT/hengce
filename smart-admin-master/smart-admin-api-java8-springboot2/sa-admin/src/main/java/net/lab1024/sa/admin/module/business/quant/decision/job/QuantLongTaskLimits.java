package net.lab1024.sa.admin.module.business.quant.decision.job;

import org.apache.commons.lang3.math.NumberUtils;

import java.time.LocalDateTime;

/** 研究与候选长任务的统一批次边界，避免错误任务参数造成超大查询。 */
public final class QuantLongTaskLimits {

    public static final int OUTCOME_FILL_DEFAULT = 2000;
    public static final int OUTCOME_FILL_MIN = 100;
    public static final int OUTCOME_FILL_MAX = 5000;
    public static final long BACKGROUND_TASK_TIMEOUT_MINUTES = 120L;

    private QuantLongTaskLimits() {
    }

    public static int outcomeFillLimit(String param) {
        int requested = NumberUtils.toInt(param, OUTCOME_FILL_DEFAULT);
        return outcomeFillLimit(requested);
    }

    public static int outcomeFillLimit(int requested) {
        return Math.max(OUTCOME_FILL_MIN, Math.min(requested, OUTCOME_FILL_MAX));
    }

    public static boolean isBackgroundTaskTimedOut(boolean running, LocalDateTime startTime, LocalDateTime now) {
        return running && startTime != null && now != null
                && !now.isBefore(startTime.plusMinutes(BACKGROUND_TASK_TIMEOUT_MINUTES));
    }
}
