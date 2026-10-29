package net.lab1024.sa.admin.module.business.quant.monitor.domain;

import org.apache.commons.lang3.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;

/** 运行监控统一任务状态，不改变各任务表原始状态。 */
public final class QuantTaskStatusProtocol {

    public static final String WAITING = "WAITING";
    public static final String RUNNING = "RUNNING";
    public static final String SUCCESS = "SUCCESS";
    public static final String PARTIAL_SUCCESS = "PARTIAL_SUCCESS";
    public static final String PAUSED = "PAUSED";
    public static final String FAILED = "FAILED";
    public static final String TIMEOUT = "TIMEOUT";
    public static final String UNKNOWN = "UNKNOWN";

    private QuantTaskStatusProtocol() {
    }

    public static String normalize(String rawStatus, LocalDateTime activityTime, LocalDateTime finishTime,
                                   LocalDateTime now, Duration timeout) {
        String status = StringUtils.defaultString(rawStatus, UNKNOWN).trim().toUpperCase(Locale.ROOT);
        if (isRunning(status) && finishTime == null && isTimedOut(activityTime, now, timeout)) return TIMEOUT;
        if ("CREATED".equals(status) || "PENDING".equals(status) || "IDLE".equals(status)
                || "QUEUED".equals(status) || "WAITING".equals(status)) return WAITING;
        if ("RUNNING".equals(status) || "RETRYING".equals(status) || "PROCESSING".equals(status)) return RUNNING;
        if ("SUCCESS".equals(status) || "COMPLETED".equals(status) || "DONE".equals(status)) return SUCCESS;
        if ("PARTIAL".equals(status) || "PARTIAL_SUCCESS".equals(status)) return PARTIAL_SUCCESS;
        if ("PAUSED".equals(status) || "STOPPED".equals(status) || "INTERRUPTED".equals(status)) return PAUSED;
        if ("FAILED".equals(status) || "ERROR".equals(status)) return FAILED;
        if (TIMEOUT.equals(status)) return TIMEOUT;
        return UNKNOWN;
    }

    private static boolean isRunning(String status) {
        return "RUNNING".equals(status) || "RETRYING".equals(status) || "PROCESSING".equals(status);
    }

    private static boolean isTimedOut(LocalDateTime activityTime, LocalDateTime now, Duration timeout) {
        return activityTime != null && now != null && timeout != null && !timeout.isNegative()
                && Duration.between(activityTime, now).compareTo(timeout) > 0;
    }
}
