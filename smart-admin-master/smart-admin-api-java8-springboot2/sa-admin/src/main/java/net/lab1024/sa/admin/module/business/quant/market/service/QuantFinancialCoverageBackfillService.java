package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantCompanyInsightService;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialCoverageBackfillStatusVO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** 使用现有免费财务接口将标准财务指标覆盖补齐到可信度门槛。 */
@Slf4j
@Service
public class QuantFinancialCoverageBackfillService {

    static final BigDecimal TARGET_COVERAGE_PCT = new BigDecimal("70.00");
    private static final int MAX_ATTEMPTS = 2;
    private static final int DATABASE_MAX_ATTEMPTS = 2;
    private static final int FAILURE_COOLDOWN_THRESHOLD = 10;
    private static final long REQUEST_INTERVAL_MILLIS = 500L;
    private static final long RETRY_INTERVAL_MILLIS = 1500L;
    private static final long DATABASE_RETRY_INTERVAL_MILLIS = 500L;
    private static final long FAILURE_COOLDOWN_MILLIS = 3000L;

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantFinancialMetricDao financialMetricDao;
    @Resource
    private QuantCompanyInsightService companyInsightService;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-financial-coverage-backfill");
        thread.setDaemon(true);
        return thread;
    });
    private final List<QuantSecurityEntity> queue = new ArrayList<>();
    private volatile boolean stopRequested;
    private volatile int cursor;
    private volatile int listedStockCount;
    private volatile int initialCoveredStockCount;
    private volatile int coveredStockCount;
    private volatile int targetCoveredStockCount;
    private volatile int totalCount;
    private volatile int processedCount;
    private volatile int successCount;
    private volatile int failedCount;
    private volatile int consecutiveFailureCount;
    private volatile int emptyDataCount;
    private volatile int insufficientMetricCount;
    private volatile int storageFailureCount;
    private volatile int requestFailureCount;
    private volatile boolean databaseUnavailable;
    private volatile boolean historicalMode;
    private volatile String currentSymbol;
    private volatile String currentSecurityName;
    private volatile String message = "尚未执行基本面覆盖补齐";
    private volatile String lastError;
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;

    public synchronized boolean startAsync() {
        return startAsync(false);
    }

    public synchronized boolean startHistoricalAsync() {
        return startAsync(true);
    }

    private boolean startAsync(boolean historical) {
        if (running.get()) return false;
        historicalMode = historical;
        LocalDate cutoffDate = LocalDate.now();
        listedStockCount = securityDao.countListedSecurities("STOCK");
        initialCoveredStockCount = financialMetricDao.countUsableStockSecurities(cutoffDate);
        coveredStockCount = initialCoveredStockCount;
        targetCoveredStockCount = targetCount(listedStockCount);
        queue.clear();
        queue.addAll(diversifyByIndustry(safe(historical
                ? securityDao.selectListedSecurities("STOCK")
                : securityDao.selectFinancialBackfillCandidates(cutoffDate))));
        cursor = 0;
        totalCount = queue.size();
        processedCount = 0;
        successCount = 0;
        failedCount = 0;
        consecutiveFailureCount = 0;
        emptyDataCount = 0;
        insufficientMetricCount = 0;
        storageFailureCount = 0;
        requestFailureCount = 0;
        databaseUnavailable = false;
        currentSymbol = null;
        currentSecurityName = null;
        lastError = null;
        stopRequested = false;
        startTime = LocalDateTime.now();
        finishTime = null;

        if (listedStockCount <= 0) {
            message = "没有可补齐的在市A股，请先同步标的主数据";
            finishTime = LocalDateTime.now();
            return true;
        }
        if (!historical && coveredStockCount >= targetCoveredStockCount) {
            message = "基本面有效覆盖已达到" + coveragePct() + "%，无需继续补齐";
            finishTime = LocalDateTime.now();
            return true;
        }
        if (!running.compareAndSet(false, true)) return false;
        message = historical
                ? "历史基本面补齐已启动，将重新抓取全部在市股票最近20个报告期"
                : "基本面覆盖补齐已启动，将补至" + TARGET_COVERAGE_PCT + "%后自动停止";
        executor.submit(() -> execute(cutoffDate));
        return true;
    }

    public boolean stop() {
        if (!running.get()) return false;
        stopRequested = true;
        message = "正在完成当前请求，随后停止";
        return true;
    }

    public QuantFinancialCoverageBackfillStatusVO getStatus() {
        if (!running.get()) refreshCoverageSnapshot();
        QuantFinancialCoverageBackfillStatusVO result = new QuantFinancialCoverageBackfillStatusVO();
        result.setRunning(running.get());
        result.setHistoricalMode(historicalMode);
        result.setStopRequested(stopRequested);
        result.setListedStockCount(listedStockCount);
        result.setInitialCoveredStockCount(initialCoveredStockCount);
        result.setCoveredStockCount(coveredStockCount);
        result.setTargetCoveredStockCount(targetCoveredStockCount);
        result.setCoveragePct(coveragePct());
        result.setTargetCoveragePct(TARGET_COVERAGE_PCT);
        result.setTotalCount(totalCount);
        result.setProcessedCount(processedCount);
        result.setSuccessCount(successCount);
        result.setFailedCount(failedCount);
        result.setConsecutiveFailureCount(consecutiveFailureCount);
        result.setEmptyDataCount(emptyDataCount);
        result.setInsufficientMetricCount(insufficientMetricCount);
        result.setStorageFailureCount(storageFailureCount);
        result.setRequestFailureCount(requestFailureCount);
        result.setProgressPct(progressPct());
        result.setRemainingCount(historicalMode
                ? Math.max(0, totalCount - processedCount) : remainingToTarget());
        result.setEstimatedRemainingSeconds(estimatedRemainingSeconds());
        result.setPhase(phase());
        result.setTargetReached(targetCoveredStockCount > 0 && coveredStockCount >= targetCoveredStockCount);
        result.setCurrentSymbol(currentSymbol);
        result.setCurrentSecurityName(currentSecurityName);
        result.setMessage(message);
        result.setLastError(lastError);
        result.setStartTime(startTime);
        result.setFinishTime(finishTime);
        return result;
    }

    private void execute(LocalDate cutoffDate) {
        boolean reachedTarget = false;
        try {
            while (cursor < queue.size() && !stopRequested) {
                QuantSecurityEntity security = queue.get(cursor);
                currentSymbol = security.getSymbol();
                currentSecurityName = security.getSecurityName();
                message = "正在补齐 " + StringUtils.defaultIfBlank(currentSecurityName, currentSymbol)
                        + "（" + currentSymbol + "）的标准财务指标";
                FetchOutcome outcome = fetchAndVerify(security, cutoffDate);
                if (outcome == FetchOutcome.SUCCESS) {
                    successCount++;
                    if (!historicalMode) coveredStockCount++;
                    consecutiveFailureCount = 0;
                } else {
                    failedCount++;
                    consecutiveFailureCount++;
                    recordFailure(outcome);
                }
                cursor++;
                processedCount++;
                if (!historicalMode && coveredStockCount >= targetCoveredStockCount) {
                    reachedTarget = true;
                    break;
                }
                if (consecutiveFailureCount > 0
                        && consecutiveFailureCount % FAILURE_COOLDOWN_THRESHOLD == 0) {
                    message = "已连续跳过" + consecutiveFailureCount
                            + "只暂不可用股票，短暂降速后继续处理后续标的";
                    pause(FAILURE_COOLDOWN_MILLIS);
                }
                pause(REQUEST_INTERVAL_MILLIS);
            }
            if (historicalMode && !stopRequested) {
                message = "历史基本面补齐已扫描完成：成功" + successCount + "只，失败" + failedCount
                        + "只；请重新执行历史评分覆盖审计";
            } else if (reachedTarget) {
                message = "基本面有效覆盖已达到" + coveragePct() + "%，任务自动完成";
            } else if (stopRequested) {
                message = "基本面覆盖补齐已手动停止；再次开始将按数据库剩余缺口继续";
            } else {
                message = "本轮基本面补齐已扫描完成，当前有效覆盖" + coveragePct()
                        + "%；失败项可在数据源恢复后重新开始";
            }
        } catch (RuntimeException exception) {
            databaseUnavailable = QuantMarketService.isCommunicationFailure(exception);
            lastError = databaseUnavailable
                    ? "MySQL连接中断：" + rootErrorMessage(exception)
                    : errorMessage(exception);
            message = databaseUnavailable
                    ? "数据库连接中断，任务已暂停；已完成进度已保留，数据库恢复后可重新开始"
                    : "基本面覆盖补齐异常停止：" + lastError;
            log.error("基本面覆盖补齐任务异常", exception);
        } finally {
            currentSymbol = null;
            currentSecurityName = null;
            finishTime = LocalDateTime.now();
            running.set(false);
        }
    }

    private FetchOutcome fetchAndVerify(QuantSecurityEntity security, LocalDate cutoffDate) {
        FetchOutcome lastOutcome = FetchOutcome.REQUEST_FAILURE;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS && !stopRequested; attempt++) {
            try {
                JSONObject result = companyInsightService.getCompany(
                        security.getSymbol(), "financial", 200, true);
                int usableCount = historicalMode
                        ? countUsableReportPeriodsWithRetry(security.getSecurityId(), cutoffDate)
                        : countUsableSecurityWithRetry(security.getSecurityId(), cutoffDate);
                int requiredCount = historicalMode ? requiredHistoricalPeriods(security, cutoffDate) : 1;
                if (usableCount >= requiredCount) {
                    return FetchOutcome.SUCCESS;
                }
                if (!hasFinancialRows(result)) {
                    lastOutcome = FetchOutcome.EMPTY_DATA;
                    lastError = security.getSymbol() + " 未返回财务指标" + warningSuffix(result);
                } else if (result != null && Boolean.FALSE.equals(result.getBoolean("persisted"))) {
                    lastOutcome = FetchOutcome.STORAGE_FAILURE;
                    lastError = security.getSymbol() + " 财务数据已返回，但标准化保存失败";
                } else {
                    lastOutcome = FetchOutcome.INSUFFICIENT_METRICS;
                    lastError = security.getSymbol() + " 标准化后不足两项有效财务指标";
                }
            } catch (RuntimeException exception) {
                if (QuantMarketService.isCommunicationFailure(exception)) throw exception;
                lastOutcome = FetchOutcome.REQUEST_FAILURE;
                lastError = security.getSymbol() + "：" + errorMessage(exception);
                log.warn("基本面覆盖补齐失败，symbol={} attempt={} error={}",
                        security.getSymbol(), attempt, lastError);
            }
            if (attempt < MAX_ATTEMPTS) pause(RETRY_INTERVAL_MILLIS);
        }
        return lastOutcome;
    }

    private boolean hasFinancialRows(JSONObject root) {
        if (root == null) return false;
        JSONArray sections = root.getJSONArray("sections");
        if (sections == null) return false;
        for (int index = 0; index < sections.size(); index++) {
            JSONObject section = sections.getJSONObject(index);
            if (section != null && "financial".equals(section.getString("key"))) {
                JSONArray rows = section.getJSONArray("rows");
                return rows != null && !rows.isEmpty();
            }
        }
        return false;
    }

    private String warningSuffix(JSONObject root) {
        JSONArray warnings = root == null ? null : root.getJSONArray("warnings");
        if (warnings == null || warnings.isEmpty()) return "";
        String warning = warnings.getString(0);
        return StringUtils.isBlank(warning) ? "" : "（" + StringUtils.abbreviate(warning, 120) + "）";
    }

    private void recordFailure(FetchOutcome outcome) {
        if (outcome == FetchOutcome.EMPTY_DATA) emptyDataCount++;
        else if (outcome == FetchOutcome.INSUFFICIENT_METRICS) insufficientMetricCount++;
        else if (outcome == FetchOutcome.STORAGE_FAILURE) storageFailureCount++;
        else if (outcome == FetchOutcome.REQUEST_FAILURE) requestFailureCount++;
    }

    /** 按行业轮转缺口股票，避免达到门槛前的补齐结果集中在单一市场或行业。 */
    List<QuantSecurityEntity> diversifyByIndustry(List<QuantSecurityEntity> candidates) {
        Map<String, List<QuantSecurityEntity>> groups = new LinkedHashMap<>();
        for (QuantSecurityEntity item : safe(candidates)) {
            if (item == null || item.getSecurityId() == null) continue;
            String industry = StringUtils.defaultIfBlank(item.getIndustryName(), "~UNKNOWN").trim();
            groups.computeIfAbsent(industry, key -> new ArrayList<>()).add(item);
        }
        List<QuantSecurityEntity> result = new ArrayList<>();
        List<Iterator<QuantSecurityEntity>> iterators = new ArrayList<>();
        for (List<QuantSecurityEntity> group : groups.values()) iterators.add(group.iterator());
        boolean appended;
        do {
            appended = false;
            for (Iterator<QuantSecurityEntity> iterator : iterators) {
                if (iterator.hasNext()) {
                    result.add(iterator.next());
                    appended = true;
                }
            }
        } while (appended);
        return result;
    }

    private int countUsableSecurityWithRetry(Long securityId, LocalDate cutoffDate) {
        for (int attempt = 1; attempt <= DATABASE_MAX_ATTEMPTS; attempt++) {
            try {
                return financialMetricDao.countUsableSecurity(securityId, cutoffDate);
            } catch (RuntimeException exception) {
                if (!QuantMarketService.isCommunicationFailure(exception)
                        || attempt >= DATABASE_MAX_ATTEMPTS) {
                    throw exception;
                }
                log.warn("财务补齐数据库校验连接中断，将换用新连接重试，securityId={} attempt={}",
                        securityId, attempt);
                pause(DATABASE_RETRY_INTERVAL_MILLIS);
            }
        }
        return 0;
    }

    private int countUsableReportPeriodsWithRetry(Long securityId, LocalDate cutoffDate) {
        for (int attempt = 1; attempt <= DATABASE_MAX_ATTEMPTS; attempt++) {
            try {
                return financialMetricDao.countUsableReportPeriods(securityId, cutoffDate);
            } catch (RuntimeException exception) {
                if (!QuantMarketService.isCommunicationFailure(exception)
                        || attempt >= DATABASE_MAX_ATTEMPTS) throw exception;
                log.warn("历史财务补齐数据库校验连接中断，将换用新连接重试，securityId={} attempt={}",
                        securityId, attempt);
                pause(DATABASE_RETRY_INTERVAL_MILLIS);
            }
        }
        return 0;
    }

    int requiredHistoricalPeriods(QuantSecurityEntity security, LocalDate cutoffDate) {
        LocalDate listed = security == null ? null : security.getListingDate();
        LocalDate start = listed == null || listed.isBefore(cutoffDate.minusYears(4))
                ? cutoffDate.minusYears(4) : listed;
        int months = Math.max(0, (cutoffDate.getYear() - start.getYear()) * 12
                + cutoffDate.getMonthValue() - start.getMonthValue());
        return Math.max(1, Math.min(12, months / 3));
    }

    private void refreshCoverageSnapshot() {
        try {
            listedStockCount = securityDao.countListedSecurities("STOCK");
            coveredStockCount = financialMetricDao.countUsableStockSecurities(LocalDate.now());
            targetCoveredStockCount = targetCount(listedStockCount);
        } catch (RuntimeException exception) {
            lastError = errorMessage(exception);
        }
    }

    int targetCount(int total) {
        if (total <= 0) return 0;
        return BigDecimal.valueOf(total).multiply(TARGET_COVERAGE_PCT)
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.CEILING).intValue();
    }

    private BigDecimal coveragePct() {
        if (listedStockCount <= 0) return BigDecimal.ZERO.setScale(2);
        return BigDecimal.valueOf(Math.max(0, coveredStockCount))
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(listedStockCount), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal progressPct() {
        if (totalCount <= 0) return BigDecimal.ZERO.setScale(2);
        return BigDecimal.valueOf(Math.min(totalCount, Math.max(0, processedCount)))
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(totalCount), 2, RoundingMode.HALF_UP);
    }

    private Long estimatedRemainingSeconds() {
        int remaining = historicalMode ? Math.max(0, totalCount - processedCount)
                : Math.min(remainingToTarget(), Math.max(0, totalCount - processedCount));
        if (!running.get() || remaining <= 0 || processedCount <= 0 || startTime == null) return null;
        long elapsedSeconds = Math.max(1L, Duration.between(startTime, LocalDateTime.now()).getSeconds());
        return Math.max(1L, (long) Math.ceil(elapsedSeconds * (remaining / (double) processedCount)));
    }

    private int remainingToTarget() {
        return Math.max(0, targetCoveredStockCount - coveredStockCount);
    }

    private String phase() {
        if (finishTime == null && startTime == null && listedStockCount <= 0) return "NOT_STARTED";
        if (listedStockCount <= 0) return "NO_DATA";
        if (running.get()) return "RUNNING";
        if (!historicalMode && targetCoveredStockCount > 0
                && coveredStockCount >= targetCoveredStockCount) return "TARGET_REACHED";
        if (databaseUnavailable) return "DATABASE_UNAVAILABLE";
        if (stopRequested) return "STOPPED";
        if (processedCount >= totalCount && totalCount > 0 && failedCount > 0) return "COMPLETED_WITH_FAILURES";
        return "COMPLETED";
    }

    void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            stopRequested = true;
        }
    }

    private String errorMessage(Throwable throwable) {
        return StringUtils.abbreviate(StringUtils.defaultIfBlank(
                throwable == null ? null : throwable.getMessage(),
                throwable == null ? "未知错误" : throwable.getClass().getSimpleName()), 500);
    }

    private String rootErrorMessage(Throwable throwable) {
        Throwable current = throwable;
        String result = null;
        while (current != null) {
            if (StringUtils.isNotBlank(current.getMessage())) result = current.getMessage();
            current = current.getCause();
        }
        return StringUtils.abbreviate(StringUtils.defaultIfBlank(result, "数据库通信失败"), 300);
    }

    private List<QuantSecurityEntity> safe(List<QuantSecurityEntity> values) {
        return values == null ? Collections.emptyList() : values;
    }

    @PreDestroy
    public void shutdown() {
        stopRequested = true;
        executor.shutdownNow();
    }

    private enum FetchOutcome {
        SUCCESS,
        EMPTY_DATA,
        INSUFFICIENT_METRICS,
        STORAGE_FAILURE,
        REQUEST_FAILURE
    }
}
