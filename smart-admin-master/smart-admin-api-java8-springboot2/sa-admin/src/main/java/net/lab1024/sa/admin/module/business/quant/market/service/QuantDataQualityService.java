package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.TickFlowClient;
import net.lab1024.sa.admin.module.business.quant.market.config.TickFlowConfig;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantDataQualityStatus;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineQualityCheckStatusVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

@Slf4j
@Service
public class QuantDataQualityService {

    private static final LocalTime DAILY_KLINE_READY_TIME = LocalTime.of(15, 30);
    private static final int QUALITY_CHECK_MAX_ATTEMPTS = 2;
    private static final int QUALITY_CHECK_BATCH_SIZE = 40;
    private Clock clock = Clock.system(ZoneId.of("Asia/Shanghai"));
    private long qualityCheckRetryDelayMillis = 300L;
    private final ExecutorService qualityCheckExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-kline-quality-check");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService qualityWorkerExecutor = Executors.newFixedThreadPool(4, runnable -> {
        Thread thread = new Thread(runnable, "quant-kline-quality-worker");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean qualityCheckRunning;
    private volatile int qualityTotal;
    private volatile int qualityCompleted;
    private volatile int qualityComplete;
    private volatile int qualityMissingLatest;
    private volatile int qualityMiddleGap;
    private volatile int qualityInsufficient;
    private volatile int qualityAnomaly;
    private volatile int qualityNoCalendar;
    private volatile int qualityFailed;
    private volatile String qualityCurrentSecurity;
    private volatile String qualityMessage = "尚未执行数据质量检查";
    private volatile String qualityLastError;
    private volatile LocalDateTime qualityStartTime;
    private volatile LocalDateTime qualityFinishTime;

    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantTradeCalendarDao tradeCalendarDao;
    @Resource private QuantDataQualityDao dataQualityDao;
    @Resource private QuantDataQualityEvaluator evaluator;
    @Resource private TickFlowClient tickFlowClient;
    @Resource private TickFlowConfig tickFlowConfig;
    private volatile boolean benchmarkCalendarAttempted;
    private volatile String calendarSource = "LOCAL_DAILY_QUOTE";

    public String checkAll() {
        return checkAll(false);
    }

    public synchronized boolean startAsync() {
        if (qualityCheckRunning) return false;
        qualityCheckRunning = true;
        qualityTotal = 0;
        qualityCompleted = 0;
        qualityComplete = 0;
        qualityMissingLatest = 0;
        qualityMiddleGap = 0;
        qualityInsufficient = 0;
        qualityAnomaly = 0;
        qualityNoCalendar = 0;
        qualityFailed = 0;
        qualityCurrentSecurity = null;
        qualityMessage = "正在准备全量日K质量检查";
        qualityLastError = null;
        qualityStartTime = LocalDateTime.now();
        qualityFinishTime = null;
        qualityCheckExecutor.submit(() -> {
            try {
                qualityMessage = checkAll(true);
            } catch (RuntimeException exception) {
                qualityLastError = safeMessage(exception);
                qualityMessage = "数据质量检查异常终止：" + qualityLastError;
                log.error("全量日K数据质量检查异常", exception);
            } finally {
                qualityCurrentSecurity = null;
                qualityFinishTime = LocalDateTime.now();
                qualityCheckRunning = false;
            }
        });
        return true;
    }

    public KlineQualityCheckStatusVO getStatus() {
        KlineQualityCheckStatusVO status = new KlineQualityCheckStatusVO();
        status.setRunning(qualityCheckRunning);
        status.setTotalCount(qualityTotal);
        status.setCompletedCount(qualityCompleted);
        status.setCompleteCount(qualityComplete);
        status.setMissingLatestCount(qualityMissingLatest);
        status.setMiddleGapCount(qualityMiddleGap);
        status.setInsufficientHistoryCount(qualityInsufficient);
        status.setAnomalyCount(qualityAnomaly);
        status.setNoCalendarCount(qualityNoCalendar);
        status.setFailedCount(qualityFailed);
        status.setProgressPct(qualityTotal <= 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(qualityCompleted * 100D / qualityTotal).setScale(2, RoundingMode.HALF_UP));
        status.setCurrentSecurity(qualityCurrentSecurity);
        status.setMessage(qualityMessage);
        status.setLastError(qualityLastError);
        status.setStartTime(qualityStartTime);
        status.setFinishTime(qualityFinishTime);
        return status;
    }

    private String checkAll(boolean publishProgress) {
        refreshCalendar(true);
        List<QuantSecurityEntity> securities = securityDao.selectList(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .eq(QuantSecurityEntity::getListedFlag, true)
                .in(QuantSecurityEntity::getSecurityType, "STOCK", "ETF")
                .orderByAsc(QuantSecurityEntity::getSecurityId));
        List<java.time.LocalDate> calendar = tradeCalendarDao.selectTradingDates();
        int complete = 0;
        int missingLatest = 0;
        int middleGap = 0;
        int insufficient = 0;
        int anomaly = 0;
        int noCalendar = 0;
        int checkFailed = 0;
        if (publishProgress) {
            qualityTotal = securities.size();
            qualityMessage = "正在检查日K历史深度、最新日期和中间缺口";
        }
        for (int from = 0; from < securities.size(); from += QUALITY_CHECK_BATCH_SIZE) {
            List<QuantSecurityEntity> batch = securities.subList(from,
                    Math.min(securities.size(), from + QUALITY_CHECK_BATCH_SIZE));
            java.util.Map<Long, List<QuantDailyQuoteEntity>> quotesBySecurity = loadQualityCheckBatch(batch);
            List<QualityCheckResult> results = publishProgress
                    ? evaluateQualityBatchParallelWithoutSave(batch, calendar, quotesBySecurity)
                    : evaluateQualityBatchSequential(batch, calendar, quotesBySecurity);
            if (publishProgress) {
                results = persistQualityBatch(results);
            }
            for (QualityCheckResult checkResult : results) {
                QuantSecurityEntity security = checkResult.security;
                if (publishProgress) qualityCurrentSecurity = security.getSecurityName() + " " + security.getSymbol();
                if (checkResult.exception != null) {
                    checkFailed++;
                    log.warn("{}数据质量检查连续{}次失败，保留上次结果并继续后续标的: {}",
                            security.getSymbol(), QUALITY_CHECK_MAX_ATTEMPTS, checkResult.exception.getMessage());
                    if (publishProgress) publishQualityProgress(complete, missingLatest, middleGap,
                            insufficient, anomaly, noCalendar, checkFailed);
                    continue;
                }
                QuantDataQualityEntity quality = checkResult.quality;
                String status = quality.getQualityStatus();
                if (QuantDataQualityStatus.COMPLETE.equals(status)) complete++;
                else if (QuantDataQualityStatus.MISSING_LATEST.equals(status)) missingLatest++;
                else if (QuantDataQualityStatus.MIDDLE_GAP.equals(status)) middleGap++;
                else if (QuantDataQualityStatus.INSUFFICIENT_HISTORY.equals(status)) insufficient++;
                else if (QuantDataQualityStatus.NO_TRADING_CALENDAR.equals(status)) noCalendar++;
                else anomaly++;
                if (publishProgress) publishQualityProgress(complete, missingLatest, middleGap,
                        insufficient, anomaly, noCalendar, checkFailed);
            }
        }
        return "质量检查完成：共" + securities.size() + "只，完整" + complete + "只，不完整" + (securities.size() - complete)
                + "只；缺最新" + missingLatest + "只，中间缺口" + middleGap + "只，历史不足" + insufficient
                + "只，价格/成交量/复权/重复异常" + anomaly + "只，交易日历缺失" + noCalendar + "只，检查失败"
                + checkFailed + "只（保留上次结果）";
    }

    private List<QualityCheckResult> evaluateQualityBatchSequential(List<QuantSecurityEntity> securities,
                                                                     List<java.time.LocalDate> calendar,
                                                                     java.util.Map<Long, List<QuantDailyQuoteEntity>> quotesBySecurity) {
        List<QualityCheckResult> results = new ArrayList<>();
        for (QuantSecurityEntity security : securities) {
            results.add(evaluateQualityOne(security, calendar, quotesBySecurity));
        }
        return results;
    }

    private List<QualityCheckResult> evaluateQualityBatchParallel(List<QuantSecurityEntity> securities,
                                                                    List<java.time.LocalDate> calendar,
                                                                    java.util.Map<Long, List<QuantDailyQuoteEntity>> quotesBySecurity) {
        List<Future<QualityCheckResult>> futures = new ArrayList<>();
        for (QuantSecurityEntity security : securities) {
            futures.add(qualityWorkerExecutor.submit(() -> evaluateQualityOne(security, calendar, quotesBySecurity)));
        }
        List<QualityCheckResult> results = new ArrayList<>();
        for (int index = 0; index < futures.size(); index++) {
            try {
                results.add(futures.get(index).get());
            } catch (Exception exception) {
                results.add(new QualityCheckResult(securities.get(index), null,
                        exception instanceof RuntimeException ? (RuntimeException) exception
                                : new IllegalStateException("质量检查工作线程失败", exception)));
            }
        }
        return results;
    }

    private List<QualityCheckResult> evaluateQualityBatchParallelWithoutSave(List<QuantSecurityEntity> securities,
                                                                               List<java.time.LocalDate> calendar,
                                                                               java.util.Map<Long, List<QuantDailyQuoteEntity>> quotesBySecurity) {
        List<Future<QualityCheckResult>> futures = new ArrayList<>();
        for (QuantSecurityEntity security : securities) {
            futures.add(qualityWorkerExecutor.submit(() -> evaluateQualityOneWithoutSave(security, calendar, quotesBySecurity)));
        }
        List<QualityCheckResult> results = new ArrayList<>();
        for (int index = 0; index < futures.size(); index++) {
            try {
                results.add(futures.get(index).get());
            } catch (Exception exception) {
                results.add(new QualityCheckResult(securities.get(index), null,
                        exception instanceof RuntimeException ? (RuntimeException) exception
                                : new IllegalStateException("质量检查工作线程失败", exception)));
            }
        }
        return results;
    }

    private QualityCheckResult evaluateQualityOne(QuantSecurityEntity security,
                                                   List<java.time.LocalDate> calendar,
                                                   java.util.Map<Long, List<QuantDailyQuoteEntity>> quotesBySecurity) {
        try {
            List<QuantDailyQuoteEntity> quotes = quotesBySecurity == null ? null
                    : quotesBySecurity.getOrDefault(security.getSecurityId(), Collections.emptyList());
            return new QualityCheckResult(security, evaluateAndSaveWithRetry(security, calendar, quotes), null);
        } catch (RuntimeException exception) {
            return new QualityCheckResult(security, null, exception);
        }
    }

    private QualityCheckResult evaluateQualityOneWithoutSave(QuantSecurityEntity security,
                                                              List<java.time.LocalDate> calendar,
                                                              java.util.Map<Long, List<QuantDailyQuoteEntity>> quotesBySecurity) {
        try {
            List<QuantDailyQuoteEntity> quotes = quotesBySecurity == null ? null
                    : quotesBySecurity.getOrDefault(security.getSecurityId(), Collections.emptyList());
            return new QualityCheckResult(security, evaluateOnlyWithRetry(security, calendar, quotes), null);
        } catch (RuntimeException exception) {
            return new QualityCheckResult(security, null, exception);
        }
    }

    private List<QualityCheckResult> persistQualityBatch(List<QualityCheckResult> results) {
        List<QuantDataQualityEntity> qualities = results.stream()
                .filter(item -> item.exception == null && item.quality != null)
                .map(item -> item.quality).collect(Collectors.toList());
        if (qualities.isEmpty()) return results;
        try {
            dataQualityDao.upsertBatch(qualities);
            return results;
        } catch (RuntimeException batchException) {
            log.warn("日K质量批量落库失败，退回逐只落库: {}", safeMessage(batchException));
            List<QualityCheckResult> persisted = new ArrayList<>();
            for (QualityCheckResult result : results) {
                if (result.exception != null || result.quality == null) {
                    persisted.add(result);
                    continue;
                }
                try {
                    dataQualityDao.upsert(result.quality);
                    persisted.add(result);
                } catch (RuntimeException exception) {
                    persisted.add(new QualityCheckResult(result.security, null, exception));
                }
            }
            return persisted;
        }
    }

    private static final class QualityCheckResult {
        private final QuantSecurityEntity security;
        private final QuantDataQualityEntity quality;
        private final RuntimeException exception;

        private QualityCheckResult(QuantSecurityEntity security, QuantDataQualityEntity quality,
                                   RuntimeException exception) {
            this.security = security;
            this.quality = quality;
            this.exception = exception;
        }
    }

    private void publishQualityProgress(int complete, int missingLatest, int middleGap,
                                        int insufficient, int anomaly, int noCalendar, int failed) {
        qualityCompleted++;
        qualityComplete = complete;
        qualityMissingLatest = missingLatest;
        qualityMiddleGap = middleGap;
        qualityInsufficient = insufficient;
        qualityAnomaly = anomaly;
        qualityNoCalendar = noCalendar;
        qualityFailed = failed;
    }

    private String safeMessage(RuntimeException exception) {
        String message = exception.getMessage();
        if (message == null || message.trim().isEmpty()) return exception.getClass().getSimpleName();
        return message.length() <= 300 ? message : message.substring(0, 300);
    }

    @PreDestroy
    public void shutdown() {
        qualityCheckExecutor.shutdownNow();
        qualityWorkerExecutor.shutdownNow();
    }

    private QuantDataQualityEntity evaluateAndSaveWithRetry(QuantSecurityEntity security,
                                                              List<java.time.LocalDate> calendar) {
        return evaluateAndSaveWithRetry(security, calendar, null);
    }

    private QuantDataQualityEntity evaluateAndSaveWithRetry(QuantSecurityEntity security,
                                                              List<java.time.LocalDate> calendar,
                                                              List<QuantDailyQuoteEntity> quotes) {
        RuntimeException lastException = null;
        for (int attempt = 1; attempt <= QUALITY_CHECK_MAX_ATTEMPTS; attempt++) {
            try {
                return quotes == null
                        ? evaluateAndSave(security, calendar, null)
                        : evaluateAndSave(security, quotes, calendar, null);
            } catch (RuntimeException exception) {
                lastException = exception;
                if (attempt < QUALITY_CHECK_MAX_ATTEMPTS) {
                    log.warn("{}数据质量检查失败，第{}次重试: {}",
                            security.getSymbol(), attempt + 1, exception.getMessage());
                    if (!sleepQualityCheckRetry()) break;
                }
            }
        }
        throw lastException == null ? new IllegalStateException("数据质量检查失败") : lastException;
    }

    private QuantDataQualityEntity evaluateOnlyWithRetry(QuantSecurityEntity security,
                                                           List<java.time.LocalDate> calendar,
                                                           List<QuantDailyQuoteEntity> quotes) {
        RuntimeException lastException = null;
        for (int attempt = 1; attempt <= QUALITY_CHECK_MAX_ATTEMPTS; attempt++) {
            try {
                List<java.time.LocalDate> completedCalendar = completedTradingDates(calendar);
                QuantDataQualityEntity quality = evaluator.evaluate(security, quotes,
                        completedCalendar, QuantKlineSyncConstants.FULL_HISTORY_COUNT, null);
                quality.setCalendarSource(calendarSource);
                return quality;
            } catch (RuntimeException exception) {
                lastException = exception;
                if (attempt < QUALITY_CHECK_MAX_ATTEMPTS) {
                    log.warn("{}数据质量检查计算失败，第{}次重试: {}",
                            security.getSymbol(), attempt + 1, exception.getMessage());
                    if (!sleepQualityCheckRetry()) break;
                }
            }
        }
        throw lastException == null ? new IllegalStateException("数据质量检查失败") : lastException;
    }

    /**
     * 批量读取失败时退回原来的逐标的读取，保证巡检可用性优先于加速。
     */
    private java.util.Map<Long, List<QuantDailyQuoteEntity>> loadQualityCheckBatch(
            List<QuantSecurityEntity> securities) {
        List<Long> securityIds = securities.stream().map(QuantSecurityEntity::getSecurityId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toList());
        if (securityIds.isEmpty()) return Collections.emptyMap();
        try {
            List<QuantDailyQuoteEntity> rows = dailyQuoteDao.selectQualityCheckQuotes(securityIds, "forward");
            java.util.Map<Long, List<QuantDailyQuoteEntity>> result = new java.util.HashMap<>();
            if (rows != null) {
                for (QuantDailyQuoteEntity row : rows) {
                    if (row == null || row.getSecurityId() == null) continue;
                    result.computeIfAbsent(row.getSecurityId(), key -> new ArrayList<>()).add(row);
                }
            }
            return result;
        } catch (RuntimeException exception) {
            log.warn("日K质量巡检批量读取失败，退回逐标的读取: {}", exception.getMessage());
            return null;
        }
    }

    private boolean sleepQualityCheckRetry() {
        try {
            Thread.sleep(qualityCheckRetryDelayMillis);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public QuantDataQualityEntity checkSecurity(Long securityId) {
        refreshCalendar(true);
        return evaluateSecurity(securityId);
    }

    public void prepareCalendarForKlineSync() {
        refreshBenchmarkCalendar();
    }

    QuantDataQualityEntity checkSecurityLocal(Long securityId) {
        refreshLocalCalendarFromQuotes();
        return evaluateSecurity(securityId);
    }

    private QuantDataQualityEntity evaluateSecurity(Long securityId) {
        QuantSecurityEntity security = securityDao.selectById(securityId);
        if (security == null) throw new BusinessException("标的不存在");
        return evaluateAndSave(security, tradeCalendarDao.selectTradingDates(), null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void markSyncFailure(Long securityId, String errorMessage) {
        QuantSecurityEntity security = securityDao.selectById(securityId);
        if (security == null) return;
        evaluateAndSave(security, tradeCalendarDao.selectTradingDates(), errorMessage);
    }

    public QuantDataQualityEntity getQuality(Long securityId) {
        return dataQualityDao.selectBySecurity(securityId, "forward");
    }

    public void requireComplete(Long securityId, String operation) {
        QuantDataQualityEntity quality = getQuality(securityId);
        if (quality == null) {
            throw new BusinessException(operation + "前请先在标的中心执行数据质量检查");
        }
        if (!QuantDataQualityStatus.COMPLETE.equals(quality.getQualityStatus())) {
            throw new BusinessException(operation + "已跳过：该标的数据质量为" + statusLabel(quality.getQualityStatus())
                    + "（" + quality.getProblemReason() + "）");
        }
    }

    public String statusLabel(String status) {
        if (QuantDataQualityStatus.COMPLETE.equals(status)) return "完整";
        if (QuantDataQualityStatus.INSUFFICIENT_HISTORY.equals(status)) return "历史不足";
        if (QuantDataQualityStatus.MISSING_LATEST.equals(status)) return "缺少最新数据";
        if (QuantDataQualityStatus.MIDDLE_GAP.equals(status)) return "中间缺口";
        if (QuantDataQualityStatus.PRICE_ANOMALY.equals(status)) return "价格异常";
        if (QuantDataQualityStatus.VOLUME_ANOMALY.equals(status)) return "成交量异常";
        if (QuantDataQualityStatus.DUPLICATE_KLINE.equals(status)) return "重复K线";
        if (QuantDataQualityStatus.ADJUST_ANOMALY.equals(status)) return "复权异常";
        if (QuantDataQualityStatus.NO_TRADING_CALENDAR.equals(status)) return "交易日历缺失";
        if (QuantDataQualityStatus.SYNC_FAILED.equals(status)) return "同步失败";
        return "未检查";
    }

    private QuantDataQualityEntity evaluateAndSave(QuantSecurityEntity security, List<java.time.LocalDate> calendar,
                                                     String syncError) {
        List<QuantDailyQuoteEntity> quotes = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, security.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .orderByAsc(QuantDailyQuoteEntity::getTradeDate));
        return evaluateAndSave(security, quotes, calendar, syncError);
    }

    private QuantDataQualityEntity evaluateAndSave(QuantSecurityEntity security,
                                                     List<QuantDailyQuoteEntity> quotes,
                                                     List<java.time.LocalDate> calendar,
                                                     String syncError) {
        List<java.time.LocalDate> completedCalendar = completedTradingDates(calendar);
        QuantDataQualityEntity quality = evaluator.evaluate(security, quotes,
                completedCalendar,
                QuantKlineSyncConstants.FULL_HISTORY_COUNT, syncError);
        quality.setCalendarSource(calendarSource);
        dataQualityDao.upsert(quality);
        return quality;
    }

    /**
     * 盘中当日K线尚未收盘，不应被当作必须存在的正式日K；收盘后预留数据落库时间。
     */
    public java.time.LocalDate completedDailyKCutoffDate() {
        LocalDateTime now = LocalDateTime.now(clock);
        return now.toLocalTime().isBefore(DAILY_KLINE_READY_TIME)
                ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    }

    public boolean isCompletedDailyK(java.time.LocalDate tradeDate) {
        return tradeDate != null && !tradeDate.isAfter(completedDailyKCutoffDate());
    }

    public java.time.LocalDate latestCompletedTradingDate() {
        refreshLocalCalendarFromQuotes();
        List<java.time.LocalDate> completed = completedTradingDates(tradeCalendarDao.selectTradingDates());
        return completed.isEmpty() ? null : completed.get(completed.size() - 1);
    }

    List<java.time.LocalDate> completedTradingDates(List<java.time.LocalDate> calendar) {
        if (calendar == null || calendar.isEmpty()) return Collections.emptyList();
        java.time.LocalDate cutoffDate = completedDailyKCutoffDate();
        return calendar.stream().filter(date -> date != null && !date.isAfter(cutoffDate))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private void refreshCalendar(boolean allowRemote) {
        if (allowRemote) {
            refreshBenchmarkCalendar();
        }
        refreshLocalCalendarFromQuotes();
    }

    /**
     * 使用本地已落库日K补齐交易日历。单标日K在收盘后同步到当天时，质量巡检必须先看到当天日期，
     * 否则会继续按旧日历判断“只能到上一交易日”。
     */
    private void refreshLocalCalendarFromQuotes() {
        java.time.LocalDate latestQuoteDate = tradeCalendarDao.selectLatestLocalQuoteDate();
        if (latestQuoteDate == null) return;
        java.time.LocalDate latestCalendarDate = tradeCalendarDao.selectLatestTradingDate();
        if (latestCalendarDate == null) {
            tradeCalendarDao.importFromLocalQuotes();
            return;
        }
        if (latestQuoteDate.isAfter(latestCalendarDate)) {
            tradeCalendarDao.importFromLocalQuotesAfter(latestCalendarDate);
        }
    }

    private synchronized void refreshBenchmarkCalendar() {
        if (!benchmarkCalendarAttempted) {
            benchmarkCalendarAttempted = true;
            try {
                List<java.time.LocalDate> dates = tickFlowClient.getDailyKlines(
                                tickFlowConfig.getCalendarBenchmarkSymbol(),
                                Math.max(QuantKlineSyncConstants.FULL_HISTORY_COUNT, tickFlowConfig.getCalendarLookbackCount()),
                                "none").stream()
                        .map(item -> item.getTradeDate()).filter(item -> item != null).distinct().collect(Collectors.toList());
                if (!dates.isEmpty()) {
                    calendarSource = "BENCHMARK_" + tickFlowConfig.getCalendarBenchmarkSymbol();
                    tradeCalendarDao.upsertBenchmarkDates(dates, calendarSource);
                }
            } catch (RuntimeException ex) {
                log.warn("基准指数交易日历同步失败，退回本地行情交易日历: {}", ex.getMessage());
            }
        }
    }
}



