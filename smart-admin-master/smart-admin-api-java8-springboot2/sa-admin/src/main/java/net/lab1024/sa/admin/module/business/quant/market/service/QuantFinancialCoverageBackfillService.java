package net.lab1024.sa.admin.module.business.quant.market.service;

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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/** 使用现有免费财务接口将标准财务指标覆盖补齐到可信度门槛。 */
@Slf4j
@Service
public class QuantFinancialCoverageBackfillService {

    static final BigDecimal TARGET_COVERAGE_PCT = new BigDecimal("70.00");
    private static final int MAX_ATTEMPTS = 2;
    private static final int MAX_CONSECUTIVE_FAILURES = 10;
    private static final long REQUEST_INTERVAL_MILLIS = 500L;
    private static final long RETRY_INTERVAL_MILLIS = 1500L;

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
    private volatile String currentSymbol;
    private volatile String currentSecurityName;
    private volatile String message = "尚未执行基本面覆盖补齐";
    private volatile String lastError;
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;

    public synchronized boolean startAsync() {
        if (running.get()) return false;
        LocalDate cutoffDate = LocalDate.now();
        List<QuantSecurityEntity> stocks = safe(securityDao.selectListedSecurities("STOCK"));
        Set<Long> coveredIds = new HashSet<>(safeIds(
                financialMetricDao.selectUsableStockSecurityIds(cutoffDate)));
        listedStockCount = stocks.size();
        initialCoveredStockCount = coveredIds.size();
        coveredStockCount = initialCoveredStockCount;
        targetCoveredStockCount = targetCount(listedStockCount);
        queue.clear();
        queue.addAll(stocks.stream()
                .filter(item -> item.getSecurityId() != null && !coveredIds.contains(item.getSecurityId()))
                .collect(Collectors.toList()));
        cursor = 0;
        totalCount = queue.size();
        processedCount = 0;
        successCount = 0;
        failedCount = 0;
        consecutiveFailureCount = 0;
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
        if (coveredStockCount >= targetCoveredStockCount) {
            message = "基本面有效覆盖已达到" + coveragePct() + "%，无需继续补齐";
            finishTime = LocalDateTime.now();
            return true;
        }
        if (!running.compareAndSet(false, true)) return false;
        message = "基本面覆盖补齐已启动，将补至" + TARGET_COVERAGE_PCT + "%后自动停止";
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
        result.setProgressPct(progressPct());
        result.setRemainingCount(targetCoveredStockCount > 0 && coveredStockCount >= targetCoveredStockCount
                ? 0 : Math.max(0, totalCount - processedCount));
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
        boolean stoppedByFailures = false;
        try {
            while (cursor < queue.size() && !stopRequested) {
                QuantSecurityEntity security = queue.get(cursor);
                currentSymbol = security.getSymbol();
                currentSecurityName = security.getSecurityName();
                message = "正在补齐 " + StringUtils.defaultIfBlank(currentSecurityName, currentSymbol)
                        + "（" + currentSymbol + "）的标准财务指标";
                boolean success = fetchAndVerify(security, cutoffDate);
                if (success) {
                    successCount++;
                    coveredStockCount++;
                    consecutiveFailureCount = 0;
                } else {
                    failedCount++;
                    consecutiveFailureCount++;
                }
                cursor++;
                processedCount++;
                if (coveredStockCount >= targetCoveredStockCount) {
                    reachedTarget = true;
                    break;
                }
                if (consecutiveFailureCount >= MAX_CONSECUTIVE_FAILURES) {
                    stoppedByFailures = true;
                    break;
                }
                pause(REQUEST_INTERVAL_MILLIS);
            }
            if (reachedTarget) {
                message = "基本面有效覆盖已达到" + coveragePct() + "%，任务自动完成";
            } else if (stoppedByFailures) {
                message = "连续" + MAX_CONSECUTIVE_FAILURES
                        + "只股票补齐失败，任务已自动停止，请检查数据源后重新开始";
            } else if (stopRequested) {
                message = "基本面覆盖补齐已手动停止；再次开始将按数据库剩余缺口继续";
            } else {
                message = "本轮基本面补齐已扫描完成，当前有效覆盖" + coveragePct()
                        + "%；失败项可在数据源恢复后重新开始";
            }
        } catch (RuntimeException exception) {
            lastError = errorMessage(exception);
            message = "基本面覆盖补齐异常停止：" + lastError;
            log.error("基本面覆盖补齐任务异常", exception);
        } finally {
            currentSymbol = null;
            currentSecurityName = null;
            finishTime = LocalDateTime.now();
            running.set(false);
        }
    }

    private boolean fetchAndVerify(QuantSecurityEntity security, LocalDate cutoffDate) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS && !stopRequested; attempt++) {
            try {
                companyInsightService.getCompany(security.getSymbol(), "financial", 200, true);
                if (financialMetricDao.countUsableSecurity(security.getSecurityId(), cutoffDate) > 0) {
                    return true;
                }
                lastError = security.getSymbol() + " 未返回至少两项有效财务指标";
            } catch (RuntimeException exception) {
                lastError = security.getSymbol() + "：" + errorMessage(exception);
                log.warn("基本面覆盖补齐失败，symbol={} attempt={} error={}",
                        security.getSymbol(), attempt, lastError);
            }
            if (attempt < MAX_ATTEMPTS) pause(RETRY_INTERVAL_MILLIS);
        }
        return false;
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
        int remaining = targetCoveredStockCount > 0 && coveredStockCount >= targetCoveredStockCount
                ? 0 : Math.max(0, totalCount - processedCount);
        if (!running.get() || remaining <= 0 || processedCount <= 0 || startTime == null) return null;
        long elapsedSeconds = Math.max(1L, Duration.between(startTime, LocalDateTime.now()).getSeconds());
        return Math.max(1L, (long) Math.ceil(elapsedSeconds * (remaining / (double) processedCount)));
    }

    private String phase() {
        if (finishTime == null && startTime == null && listedStockCount <= 0) return "NOT_STARTED";
        if (listedStockCount <= 0) return "NO_DATA";
        if (running.get()) return "RUNNING";
        if (targetCoveredStockCount > 0 && coveredStockCount >= targetCoveredStockCount) return "TARGET_REACHED";
        if (stopRequested) return "STOPPED";
        if (consecutiveFailureCount >= MAX_CONSECUTIVE_FAILURES) return "COMPLETED_WITH_FAILURES";
        if (processedCount >= totalCount && totalCount > 0 && failedCount > 0) return "COMPLETED_WITH_FAILURES";
        return "COMPLETED";
    }

    private void pause(long millis) {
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

    private List<QuantSecurityEntity> safe(List<QuantSecurityEntity> values) {
        return values == null ? Collections.emptyList() : values;
    }

    private List<Long> safeIds(List<Long> values) {
        return values == null ? Collections.emptyList() : values;
    }

    @PreDestroy
    public void shutdown() {
        stopRequested = true;
        executor.shutdownNow();
    }
}
