package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantDataSourceCircuitBreakerConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataSourceHealthRecordDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceDiagnosticVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthTrendVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthVO;
import net.lab1024.sa.admin.module.business.quant.market.exception.QuantDataSourceErrorClassifier;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantOpsNotificationService;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 统一记录外部量化数据源的最近健康状态，并提供轻量级熔断保护。 */
@Service
public class QuantDataSourceHealthService {

    private static final String CIRCUIT_CLOSED = "CLOSED";
    private static final String CIRCUIT_HALF_OPEN = "HALF_OPEN";
    private static final String CIRCUIT_OPEN = "OPEN";
    private static final String CIRCUIT_DISABLED = "DISABLED";
    private static final long HEALTH_READ_CACHE_MILLIS = 30_000L;

    private final Map<String, HealthState> states = new ConcurrentHashMap<>();
    private volatile CachedHealthList cachedHealthList;
    private volatile CachedDiagnostics cachedDiagnostics;

    @Resource
    private QuantDataSourceHealthRecordDao healthRecordDao;

    @Resource
    private QuantDataSourceCircuitBreakerConfig circuitBreakerConfig;
    @Resource
    private QuantOpsNotificationService opsNotificationService;

    /**
     * 请求外部数据源前调用。若熔断未恢复，直接抛出可读业务异常，避免继续打到不可用源。
     */
    public void assertRequestAllowed(String sourceCode, String sourceName, String baseUrl, String operation) {
        if (circuitBreakerConfig == null || !circuitBreakerConfig.isEnabled()) {
            return;
        }
        HealthState state = state(sourceCode, sourceName);
        synchronized (state) {
            LocalDateTime now = LocalDateTime.now();
            state.sourceName = StringUtils.defaultIfBlank(sourceName, state.sourceName);
            state.baseUrl = baseUrl;
            if (CIRCUIT_OPEN.equals(state.circuitStatus)) {
                if (state.circuitOpenUntil != null && now.isBefore(state.circuitOpenUntil)) {
                    state.status = "CIRCUIT_OPEN";
                    state.lastOperation = StringUtils.defaultIfBlank(operation, state.lastOperation);
                    state.lastCheckTime = now;
                    state.note = circuitMessage(state, now);
                    notifyCircuitOpen(state, operation, now);
                    throw new BusinessException(QuantDataSourceErrorClassifier.format(
                            QuantDataSourceErrorClassifier.Category.CIRCUIT_OPEN,
                            state.sourceName, state.lastOperation, state.note));
                }
                state.circuitStatus = CIRCUIT_HALF_OPEN;
                state.status = "HALF_OPEN";
                state.lastOperation = StringUtils.defaultIfBlank(operation, state.lastOperation);
                state.lastCheckTime = now;
                state.note = "数据源熔断冷却结束，允许一次探测请求";
            }
        }
    }

    public void recordSuccess(String sourceCode, String sourceName, String baseUrl,
                              String operation, long latencyMillis, String note) {
        HealthState state = state(sourceCode, sourceName);
        synchronized (state) {
            LocalDateTime now = LocalDateTime.now();
            state.sourceName = StringUtils.defaultIfBlank(sourceName, state.sourceName);
            state.baseUrl = baseUrl;
            state.enabled = true;
            state.status = "UP";
            state.lastOperation = operation;
            state.lastCheckTime = now;
            state.lastSuccessTime = now;
            recordLatency(state, latencyMillis);
            state.consecutiveFailures = 0;
            state.successCount++;
            state.lastError = null;
            closeCircuit(state);
            state.note = note;
            persistRequest(state, operation, true, latencyMillis, null, note);
        }
    }

    public void recordFailure(String sourceCode, String sourceName, String baseUrl,
                              String operation, long latencyMillis, String error) {
        HealthState state = state(sourceCode, sourceName);
        synchronized (state) {
            LocalDateTime now = LocalDateTime.now();
            state.sourceName = StringUtils.defaultIfBlank(sourceName, state.sourceName);
            state.baseUrl = baseUrl;
            state.enabled = true;
            state.status = "DOWN";
            state.lastOperation = operation;
            state.lastCheckTime = now;
            state.lastFailureTime = now;
            recordLatency(state, latencyMillis);
            if (isTimeout(error)) {
                state.timeoutCount++;
            }
            state.consecutiveFailures++;
            state.failureCount++;
            state.lastError = StringUtils.abbreviate(StringUtils.defaultIfBlank(error, "未知错误"), 500);
            state.note = "最近一次请求失败，盘中行情和同步任务可能降级或停止";
            maybeOpenCircuit(state, operation, state.lastError, now);
            persistRequest(state, operation, false, latencyMillis, state.lastError, state.note);
        }
    }

    public void recordCacheStatus(String sourceCode, String cacheStatus) {
        if (StringUtils.isBlank(cacheStatus)) {
            return;
        }
        HealthState state = states.get(sourceCode);
        if (state == null) {
            return;
        }
        synchronized (state) {
            String normalized = cacheStatus.trim().toUpperCase();
            if ("HIT".equals(normalized) || "STALE".equals(normalized) || "REFRESHING".equals(normalized)) {
                state.cacheHitCount++;
                persistCache(sourceCode, true);
            } else if ("MISS".equals(normalized) || "LIVE".equals(normalized)) {
                state.cacheMissCount++;
                persistCache(sourceCode, false);
            }
        }
    }

    public void recordFallback(String sourceCode, String reason) {
        HealthState state = states.get(sourceCode);
        if (state == null) {
            return;
        }
        synchronized (state) {
            state.fallbackCount++;
            state.note = StringUtils.abbreviate(StringUtils.defaultIfBlank(reason, "数据源发生降级"), 500);
            persistFallback(sourceCode, state.note);
        }
    }

    public void recordDisabled(String sourceCode, String sourceName, String baseUrl, String note) {
        HealthState state = state(sourceCode, sourceName);
        synchronized (state) {
            state.sourceName = StringUtils.defaultIfBlank(sourceName, state.sourceName);
            state.baseUrl = baseUrl;
            state.enabled = false;
            state.status = "DISABLED";
            state.circuitStatus = CIRCUIT_DISABLED;
            state.lastOperation = "CONFIG";
            state.lastCheckTime = LocalDateTime.now();
            state.note = StringUtils.defaultIfBlank(note, "数据源未启用");
            persistRequest(state, state.lastOperation, false, 0L, state.note, state.note);
        }
    }

    public QuantDataSourceHealthVO snapshot(String sourceCode) {
        HealthState state = states.get(sourceCode);
        return state == null ? null : copy(state);
    }

    public List<QuantDataSourceHealthVO> list() {
        CachedHealthList current = cachedHealthList;
        long now = System.currentTimeMillis();
        if (current != null && now - current.createdAtMillis < HEALTH_READ_CACHE_MILLIS) {
            return new ArrayList<>(current.values);
        }
        synchronized (this) {
            current = cachedHealthList;
            now = System.currentTimeMillis();
            if (current != null && now - current.createdAtMillis < HEALTH_READ_CACHE_MILLIS) {
                return new ArrayList<>(current.values);
            }
            List<QuantDataSourceHealthVO> values = loadHealthList();
            cachedHealthList = new CachedHealthList(now, values);
            return new ArrayList<>(values);
        }
    }

    private List<QuantDataSourceHealthVO> loadHealthList() {
        Map<String, QuantDataSourceHealthTrendVO> trendMap = trendMap(24);
        List<QuantDataSourceHealthVO> result = new ArrayList<>();
        for (HealthState state : states.values()) {
            QuantDataSourceHealthVO vo = copy(state);
            vo.setRecentTrend(trendMap.get(vo.getSourceCode()));
            result.add(vo);
        }
        for (QuantDataSourceHealthTrendVO trend : trendMap.values()) {
            if (!states.containsKey(trend.getSourceCode())) {
                QuantDataSourceHealthVO vo = new QuantDataSourceHealthVO();
                vo.setSourceCode(trend.getSourceCode());
                vo.setSourceName(trend.getSourceName());
                vo.setStatus(StringUtils.defaultIfBlank(trend.getLatestStatus(), "UNKNOWN"));
                vo.setLastCheckTime(trend.getLatestBucketTime());
                vo.setRequestCount(trend.getRequestCount());
                vo.setSuccessCount(trend.getSuccessCount());
                vo.setFailureCount(trend.getFailureCount());
                vo.setTimeoutCount(trend.getTimeoutCount());
                vo.setCacheHitCount(trend.getCacheHitCount());
                vo.setCacheMissCount(trend.getCacheMissCount());
                vo.setFallbackCount(trend.getFallbackCount());
                vo.setAvgLatencyMillis(trend.getAvgLatencyMillis());
                vo.setMaxLatencyMillis(trend.getMaxLatencyMillis());
                vo.setLastError(trend.getLastError());
                vo.setRecentTrend(trend);
                result.add(vo);
            }
        }
        result.sort(Comparator.comparing(QuantDataSourceHealthVO::getSourceCode));
        return result;
    }

    public List<QuantDataSourceHealthTrendVO> trends(int hours) {
        int safeHours = Math.max(1, Math.min(hours, 24 * 90));
        if (healthRecordDao == null) {
            return Collections.emptyList();
        }
        try {
            return healthRecordDao.trendSummary(LocalDateTime.now().minusHours(safeHours), safeHours);
        } catch (DataAccessException exception) {
            return Collections.emptyList();
        }
    }

    public QuantDataSourceDiagnosticVO diagnostics() {
        CachedDiagnostics current = cachedDiagnostics;
        long now = System.currentTimeMillis();
        if (current != null && now - current.createdAtMillis < HEALTH_READ_CACHE_MILLIS) {
            return current.value;
        }
        synchronized (this) {
            current = cachedDiagnostics;
            now = System.currentTimeMillis();
            if (current != null && now - current.createdAtMillis < HEALTH_READ_CACHE_MILLIS) {
                return current.value;
            }
            QuantDataSourceDiagnosticVO result = loadDiagnostics();
            cachedDiagnostics = new CachedDiagnostics(now, result);
            return result;
        }
    }

    private QuantDataSourceDiagnosticVO loadDiagnostics() {
        QuantDataSourceDiagnosticVO result = new QuantDataSourceDiagnosticVO();
        result.setGeneratedTime(LocalDateTime.now());
        result.setTrend7Days(trends(24 * 7));
        result.setTrend30Days(trends(24 * 30));
        if (healthRecordDao == null) {
            return result;
        }
        LocalDateTime fromTime = LocalDateTime.now().minusDays(30);
        try {
            List<QuantDataSourceDiagnosticVO.FailureReason> rows = healthRecordDao.failureReasons(fromTime, 100);
            result.setFailureReasonTop(aggregateFailureReasons(rows, 5));
            result.setSlowOperationTop(healthRecordDao.slowOperations(fromTime, 5));
        } catch (DataAccessException exception) {
            // 兼容尚未执行健康趋势增量 SQL 的环境，监控总览仍可返回其他内容。
        }
        return result;
    }

    private static class CachedHealthList {
        private final long createdAtMillis;
        private final List<QuantDataSourceHealthVO> values;

        private CachedHealthList(long createdAtMillis, List<QuantDataSourceHealthVO> values) {
            this.createdAtMillis = createdAtMillis;
            this.values = values;
        }
    }

    private static class CachedDiagnostics {
        private final long createdAtMillis;
        private final QuantDataSourceDiagnosticVO value;

        private CachedDiagnostics(long createdAtMillis, QuantDataSourceDiagnosticVO value) {
            this.createdAtMillis = createdAtMillis;
            this.value = value;
        }
    }

    private List<QuantDataSourceDiagnosticVO.FailureReason> aggregateFailureReasons(
            List<QuantDataSourceDiagnosticVO.FailureReason> rows, int limit) {
        Map<QuantDataSourceErrorClassifier.Category, QuantDataSourceDiagnosticVO.FailureReason> grouped = new LinkedHashMap<>();
        for (QuantDataSourceDiagnosticVO.FailureReason row : rows) {
            QuantDataSourceErrorClassifier.Category category = QuantDataSourceErrorClassifier.classify(row.getReasonSample());
            QuantDataSourceDiagnosticVO.FailureReason target = grouped.get(category);
            if (target == null) {
                target = new QuantDataSourceDiagnosticVO.FailureReason();
                target.setCategory(category.name());
                target.setCategoryLabel(category.getLabel());
                target.setReasonSample(StringUtils.abbreviate(row.getReasonSample(), 180));
                grouped.put(category, target);
            }
            target.setFailureCount(value(target.getFailureCount()) + value(row.getFailureCount()));
            target.setSourceCodes(mergeSourceCodes(target.getSourceCodes(), row.getSourceCodes()));
            if (row.getLatestTime() != null && (target.getLatestTime() == null || row.getLatestTime().isAfter(target.getLatestTime()))) {
                target.setLatestTime(row.getLatestTime());
            }
        }
        List<QuantDataSourceDiagnosticVO.FailureReason> result = new ArrayList<>(grouped.values());
        result.sort((left, right) -> Long.compare(value(right.getFailureCount()), value(left.getFailureCount())));
        return result.size() <= limit ? result : new ArrayList<>(result.subList(0, limit));
    }

    private String mergeSourceCodes(String first, String second) {
        Set<String> values = new LinkedHashSet<>();
        addSourceCodes(values, first);
        addSourceCodes(values, second);
        return StringUtils.join(values, ",");
    }

    private void addSourceCodes(Set<String> values, String sourceCodes) {
        if (StringUtils.isBlank(sourceCodes)) {
            return;
        }
        for (String sourceCode : sourceCodes.split(",")) {
            if (StringUtils.isNotBlank(sourceCode)) {
                values.add(sourceCode.trim());
            }
        }
    }

    private long value(Long value) {
        return value == null ? 0L : value;
    }

    public int cleanupHistory(int keepDays) {
        int safeDays = Math.max(7, keepDays);
        if (healthRecordDao == null) {
            return 0;
        }
        try {
            return healthRecordDao.deleteBefore(LocalDateTime.now().minusDays(safeDays));
        } catch (DataAccessException exception) {
            return 0;
        }
    }

    private Map<String, QuantDataSourceHealthTrendVO> trendMap(int hours) {
        Map<String, QuantDataSourceHealthTrendVO> result = new HashMap<>();
        for (QuantDataSourceHealthTrendVO trend : trends(hours)) {
            result.put(trend.getSourceCode(), trend);
        }
        return result;
    }

    private void maybeOpenCircuit(HealthState state, String operation, String error, LocalDateTime now) {
        if (circuitBreakerConfig == null || !circuitBreakerConfig.isEnabled()) {
            return;
        }
        int threshold = Math.max(1, circuitBreakerConfig.getFailureThreshold());
        boolean shouldOpen = CIRCUIT_HALF_OPEN.equals(state.circuitStatus)
                || state.consecutiveFailures >= threshold
                || isRateLimited(error);
        if (!shouldOpen) {
            return;
        }
        int seconds = isRateLimited(error)
                ? circuitBreakerConfig.getRateLimitOpenSeconds()
                : (isTimeout(error) ? circuitBreakerConfig.getTimeoutOpenSeconds() : circuitBreakerConfig.getOpenSeconds());
        seconds = Math.max(circuitBreakerConfig.getMinOpenSeconds(), Math.min(circuitBreakerConfig.getMaxOpenSeconds(), seconds));
        state.circuitStatus = CIRCUIT_OPEN;
        state.status = "CIRCUIT_OPEN";
        state.circuitOpenedTime = now;
        state.circuitOpenUntil = now.plusSeconds(seconds);
        state.circuitOpenCount++;
        state.circuitReason = StringUtils.abbreviate(StringUtils.defaultIfBlank(error, operation + "连续失败"), 500);
        state.note = circuitMessage(state, now);
        notifyCircuitOpen(state, operation, now);
    }

    private void closeCircuit(HealthState state) {
        state.circuitStatus = CIRCUIT_CLOSED;
        state.circuitOpenUntil = null;
        state.circuitReason = null;
    }


    private void notifyCircuitOpen(HealthState state, String operation, LocalDateTime now) {
        if (opsNotificationService == null) {
            return;
        }
        try {
            String content = opsNotificationService.htmlLine("数据源", state.sourceName + " / " + state.sourceCode)
                    + opsNotificationService.htmlLine("操作", StringUtils.defaultIfBlank(operation, state.lastOperation))
                    + opsNotificationService.htmlLine("连续失败", state.consecutiveFailures)
                    + opsNotificationService.htmlLine("熔断至", state.circuitOpenUntil)
                    + opsNotificationService.htmlLine("原因", state.circuitReason);
            opsNotificationService.notifyAdmin("DATA_SOURCE_CIRCUIT_OPEN", "WARN",
                    "衡策量化：数据源已熔断", content,
                    "data-source-circuit:" + state.sourceCode + ":" + StringUtils.defaultIfBlank(operation, "UNKNOWN")
                            + ":" + now.toLocalDate() + ":" + now.getHour());
        } catch (RuntimeException exception) {
            // 数据源健康记录不能因为通知失败影响行情主链路。
        }
    }

    private String circuitMessage(HealthState state, LocalDateTime now) {
        long remainSeconds = state.circuitOpenUntil == null ? 0L : Math.max(0L, java.time.Duration.between(now, state.circuitOpenUntil).getSeconds());
        String remainText = remainSeconds <= 0 ? "即将尝试恢复" : "约" + remainSeconds + "秒后尝试恢复";
        return "数据源已熔断保护（" + remainText + "）：" + StringUtils.defaultIfBlank(state.circuitReason, "连续失败");
    }

    private void persistRequest(HealthState state, String operation, boolean success, long latencyMillis, String error, String note) {
        // Daily K-line backfills can issue thousands of requests. Persisting
        // one health upsert per request serializes on the same MySQL table and
        // dominates sync time; circuit state and counters remain in memory,
        // while periodic probes continue to persist health snapshots.
        if ("DAILY_KLINE".equalsIgnoreCase(operation)) {
            return;
        }
        if (healthRecordDao == null) {
            return;
        }
        try {
            healthRecordDao.upsertRequest(state.sourceCode, state.sourceName, state.baseUrl,
                    StringUtils.defaultIfBlank(operation, "UNKNOWN"), bucketNow(), success ? "UP" : state.status,
                    success ? 1L : 0L, success ? 0L : 1L, isTimeout(error) ? 1L : 0L,
                    Math.max(0L, latencyMillis), StringUtils.abbreviate(error, 500), StringUtils.abbreviate(note, 500));
        } catch (DataAccessException ignored) {
            // 兼容未执行增量SQL的环境：健康趋势落库失败不影响行情请求主链路。
        }
    }

    private void persistCache(String sourceCode, boolean hit) {
        if (healthRecordDao == null) {
            return;
        }
        try {
            healthRecordDao.increaseCache(sourceCode, bucketNow(), hit ? 1L : 0L, hit ? 0L : 1L);
        } catch (DataAccessException ignored) {
            // 同上，表不存在时静默降级为内存统计。
        }
    }

    private void persistFallback(String sourceCode, String reason) {
        if (healthRecordDao == null) {
            return;
        }
        try {
            healthRecordDao.increaseFallback(sourceCode, bucketNow(), StringUtils.abbreviate(reason, 500));
        } catch (DataAccessException ignored) {
            // 同上，表不存在时静默降级为内存统计。
        }
    }

    private LocalDateTime bucketNow() {
        return LocalDateTime.now().withSecond(0).withNano(0);
    }

    private void recordLatency(HealthState state, long latencyMillis) {
        state.lastLatencyMillis = Math.max(0L, latencyMillis);
        state.requestCount++;
        state.totalLatencyMillis += state.lastLatencyMillis;
        state.maxLatencyMillis = Math.max(state.maxLatencyMillis, state.lastLatencyMillis);
    }

    private boolean isTimeout(String error) {
        String value = StringUtils.defaultString(error).toLowerCase();
        return value.contains("timeout") || value.contains("timed out")
                || value.contains("read timed") || value.contains("sockettimeoutexception")
                || value.contains("超时");
    }

    private boolean isRateLimited(String error) {
        String value = StringUtils.defaultString(error).toLowerCase();
        return value.contains("429") || value.contains("rate limit") || value.contains("too many")
                || value.contains("频率") || value.contains("限流") || value.contains("额度") || value.contains("超限");
    }

    private HealthState state(String sourceCode, String sourceName) {
        return states.computeIfAbsent(sourceCode, key -> new HealthState(key, sourceName));
    }

    private QuantDataSourceHealthVO copy(HealthState state) {
        synchronized (state) {
            QuantDataSourceHealthVO vo = new QuantDataSourceHealthVO();
            vo.setSourceCode(state.sourceCode);
            vo.setSourceName(state.sourceName);
            vo.setStatus(state.status);
            vo.setEnabled(state.enabled);
            vo.setBaseUrl(state.baseUrl);
            vo.setLastOperation(state.lastOperation);
            vo.setLastCheckTime(state.lastCheckTime);
            vo.setLastSuccessTime(state.lastSuccessTime);
            vo.setLastFailureTime(state.lastFailureTime);
            vo.setLastLatencyMillis(state.lastLatencyMillis);
            vo.setAvgLatencyMillis(state.requestCount <= 0 ? null : state.totalLatencyMillis / state.requestCount);
            vo.setMaxLatencyMillis(state.maxLatencyMillis <= 0 ? null : state.maxLatencyMillis);
            vo.setRequestCount(state.requestCount);
            vo.setTimeoutCount(state.timeoutCount);
            vo.setCacheHitCount(state.cacheHitCount);
            vo.setCacheMissCount(state.cacheMissCount);
            vo.setFallbackCount(state.fallbackCount);
            long cacheTotal = state.cacheHitCount + state.cacheMissCount;
            vo.setCacheHitRatioPct(cacheTotal <= 0 ? BigDecimal.ZERO : BigDecimal.valueOf(state.cacheHitCount * 100.0 / cacheTotal).setScale(2, RoundingMode.HALF_UP));
            vo.setConsecutiveFailures(state.consecutiveFailures);
            vo.setSuccessCount(state.successCount);
            vo.setFailureCount(state.failureCount);
            vo.setLastError(state.lastError);
            vo.setNote(state.note);
            vo.setCircuitStatus(state.circuitStatus);
            vo.setCircuitOpenedTime(state.circuitOpenedTime);
            vo.setCircuitOpenUntil(state.circuitOpenUntil);
            vo.setCircuitReason(state.circuitReason);
            vo.setCircuitOpenCount(state.circuitOpenCount);
            return vo;
        }
    }

    private static class HealthState {
        private final String sourceCode;
        private String sourceName;
        private String status = "UNKNOWN";
        private Boolean enabled = true;
        private String baseUrl;
        private String lastOperation;
        private LocalDateTime lastCheckTime;
        private LocalDateTime lastSuccessTime;
        private LocalDateTime lastFailureTime;
        private Long lastLatencyMillis;
        private Long requestCount = 0L;
        private Long totalLatencyMillis = 0L;
        private Long maxLatencyMillis = 0L;
        private Long timeoutCount = 0L;
        private Long cacheHitCount = 0L;
        private Long cacheMissCount = 0L;
        private Long fallbackCount = 0L;
        private Integer consecutiveFailures = 0;
        private Long successCount = 0L;
        private Long failureCount = 0L;
        private String lastError;
        private String note = "尚未发起数据源请求";
        private String circuitStatus = CIRCUIT_CLOSED;
        private LocalDateTime circuitOpenedTime;
        private LocalDateTime circuitOpenUntil;
        private String circuitReason;
        private Long circuitOpenCount = 0L;

        private HealthState(String sourceCode, String sourceName) {
            this.sourceCode = sourceCode;
            this.sourceName = sourceName;
        }
    }
}
