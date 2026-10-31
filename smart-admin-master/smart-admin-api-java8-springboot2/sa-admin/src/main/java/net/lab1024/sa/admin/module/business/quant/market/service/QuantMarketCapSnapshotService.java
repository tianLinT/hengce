package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityMarketCapSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantMarketCapHistoryDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityMarketCapSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantMarketCapBackfillStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantMarketCapCoverageVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 手动触发的评分日市值持久化；不会跟随日K同步自动执行。 */
@Service
@Slf4j
public class QuantMarketCapSnapshotService {
    private static final int UPSERT_BATCH_SIZE = 100;
    private static final int FAILURE_MEMORY_LIMIT = 20;
    private static final int FETCH_PARALLELISM = 3;
    private static final long BATCH_TIMEOUT_MINUTES = 3L;
    private static final long INTER_BATCH_YIELD_MILLIS = 15L;

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantSecurityMarketCapSnapshotDao marketCapSnapshotDao;
    @Resource
    private AkshareSecurityDataClient akshareSecurityDataClient;
    @Resource
    private PlatformTransactionManager transactionManager;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-market-cap-backfill");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService workerExecutor = Executors.newFixedThreadPool(FETCH_PARALLELISM, runnable -> {
        Thread thread = new Thread(runnable, "quant-market-cap-fetch-worker");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService coverageExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-market-cap-coverage");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean coverageRefreshRunning = new AtomicBoolean(false);
    private final List<QuantSecurityEntity> queue = new ArrayList<>();
    private final List<QuantSecurityEntity> failedSecurities = new ArrayList<>();
    private final LinkedHashMap<String, String> recentFailures = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> recentSkips = new LinkedHashMap<>();
    private final Object databaseWriteLock = new Object();
    private volatile boolean pauseRequested;
    private volatile boolean paused;
    private volatile int requestedCount = 2000;
    private volatile int cursor;
    private volatile int totalCount;
    private volatile int processedCount;
    private volatile int successCount;
    private volatile int failedCount;
    private volatile int skippedCount;
    private volatile int writtenRows;
    private volatile String currentSymbol;
    private volatile String message = "尚未执行评分日市值回填";
    private volatile String lastError;
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;
    private volatile QuantMarketCapCoverageVO cachedCoverage;

    public int syncSecurity(Long securityId, Integer count, boolean forceRefresh) {
        QuantSecurityEntity security = securityId == null ? null : securityDao.selectById(securityId);
        if (security == null || !"STOCK".equalsIgnoreCase(security.getSecurityType())) {
            throw new BusinessException("仅支持同步已存在的股票市值历史");
        }
        return syncSecurity(security, count, forceRefresh);
    }

    private int syncSecurity(QuantSecurityEntity security, Integer count, boolean forceRefresh) {
        return syncSecurity(security, count, forceRefresh, null);
    }

    private int syncSecurity(QuantSecurityEntity security, Integer count, boolean forceRefresh,
                             LocalDate knownEarliestMissing) {
        int safeCount = Math.max(1, Math.min(count == null ? 2000 : count, 5000));
        if (!forceRefresh) safeCount = knownEarliestMissing == null
                ? adaptiveFetchCount(security.getSecurityId(), safeCount)
                : adaptiveFetchCount(knownEarliestMissing, safeCount);
        QuantMarketCapHistoryDTO history = akshareSecurityDataClient.getMarketCapHistory(
                security.getSymbol(), safeCount, forceRefresh);
        List<QuantSecurityMarketCapSnapshotEntity> rows = convert(security.getSecurityId(), history);
        if (rows.isEmpty()) throw new BusinessException("数据源未返回可靠的评分日市值快照");
        if (!forceRefresh) rows = missingReliableRows(security.getSecurityId(), rows);
        if (rows.isEmpty()) return 0;
        final List<QuantSecurityMarketCapSnapshotEntity> rowsToWrite = rows;
        // 远端抓取保持小并发，但 SQL 统一单路写入，避免三个连接同时占满 MySQL。
        synchronized (databaseWriteLock) {
            int affected = 0;
            TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
            for (int from = 0; from < rowsToWrite.size(); from += UPSERT_BATCH_SIZE) {
                List<QuantSecurityMarketCapSnapshotEntity> batch = new ArrayList<>(rowsToWrite.subList(
                        from, Math.min(rowsToWrite.size(), from + UPSERT_BATCH_SIZE)));
                Integer batchAffected = transactionTemplate.execute(status -> upsertOnce(batch));
                affected += batchAffected == null ? 0 : batchAffected;
            }
            return affected;
        }
    }

    private int adaptiveFetchCount(Long securityId, int maximumCount) {
        LocalDate endDate = LocalDate.now();
        LocalDate earliestMissing = marketCapSnapshotDao.selectEarliestMissingTradeDate(
                securityId, endDate.minusYears(7), endDate);
        if (earliestMissing == null) return maximumCount;
        return adaptiveFetchCount(earliestMissing, maximumCount);
    }

    private int adaptiveFetchCount(LocalDate earliestMissing, int maximumCount) {
        LocalDate endDate = LocalDate.now();
        long calendarDays = Math.max(0L, ChronoUnit.DAYS.between(earliestMissing, endDate));
        long estimatedSessions = (calendarDays * 5L + 6L) / 7L;
        int requiredCount = (int) Math.min(5000L, Math.max(40L, estimatedSessions + 20L));
        return Math.min(maximumCount, requiredCount);
    }

    private List<QuantSecurityMarketCapSnapshotEntity> missingReliableRows(
            Long securityId, List<QuantSecurityMarketCapSnapshotEntity> rows) {
        if (securityId == null || rows == null || rows.isEmpty()) return rows;
        LocalDate startDate = rows.get(0).getTradeDate();
        LocalDate endDate = startDate;
        for (QuantSecurityMarketCapSnapshotEntity row : rows) {
            if (row == null || row.getTradeDate() == null) continue;
            if (startDate == null || row.getTradeDate().isBefore(startDate)) startDate = row.getTradeDate();
            if (endDate == null || row.getTradeDate().isAfter(endDate)) endDate = row.getTradeDate();
        }
        if (startDate == null || endDate == null) return rows;
        List<LocalDate> existing = marketCapSnapshotDao.selectReliableTradeDates(securityId, startDate, endDate);
        if (existing == null || existing.isEmpty()) return rows;
        Set<LocalDate> coveredDates = new HashSet<>(existing);
        List<QuantSecurityMarketCapSnapshotEntity> missing = new ArrayList<>();
        for (QuantSecurityMarketCapSnapshotEntity row : rows) {
            if (row != null && !coveredDates.contains(row.getTradeDate())) missing.add(row);
        }
        return missing;
    }

    public synchronized boolean startAsync(Integer count) {
        if (running.get() || paused) return false;
        ensureTableReady();
        LocalDate endDate = LocalDate.now();
        List<QuantSecurityEntity> securities = securityDao.selectMarketCapBackfillUniverse(endDate);
        markCoverageReady(endDate.minusYears(7), endDate);
        return startQueue(securities, count, false);
    }

    public synchronized boolean retryFailedAsync() {
        if (running.get() || (paused && cursor < queue.size()) || failedSecurities.isEmpty()) return false;
        return startQueue(new ArrayList<>(failedSecurities), requestedCount, true);
    }

    private boolean startQueue(List<QuantSecurityEntity> candidates, Integer count, boolean retry) {
        queue.clear();
        requestedCount = Math.max(1, Math.min(count == null ? 2000 : count, 5000));
        cursor = 0;
        totalCount = candidates == null ? 0 : candidates.size();
        processedCount = 0;
        successCount = 0;
        failedCount = 0;
        skippedCount = 0;
        writtenRows = 0;
        currentSymbol = null;
        lastError = null;
        pauseRequested = false;
        paused = false;
        startTime = LocalDateTime.now().withNano(0);
        finishTime = null;
        failedSecurities.clear();
        recentFailures.clear();
        recentSkips.clear();
        if (candidates != null) {
            for (QuantSecurityEntity candidate : candidates) {
                if (isUnsupportedMarketCapSecurity(candidate)) {
                    processedCount++;
                    skippedCount++;
                    rememberSkip(candidate == null ? null : candidate.getSymbol(), unsupportedReason(candidate));
                } else {
                    queue.add(candidate);
                }
            }
        }
        queue.sort(Comparator.comparingInt(this::marketPriority)
                .thenComparing(item -> StringUtils.defaultString(item.getSymbol())));
        if (queue.isEmpty()) {
            message = retry ? "没有可重试的市值回填失败标的"
                    : skippedCount > 0 ? "没有数据源支持范围内的股票可回填，已跳过" + skippedCount + "只"
                    : "验证区间没有股票可回填";
            finishTime = LocalDateTime.now().withNano(0);
            return true;
        }
        if (!running.compareAndSet(false, true)) return false;
        message = retry ? "评分日市值失败重试已启动" : "评分日市值全市场回填已启动";
        executor.submit(this::executeQueue);
        return true;
    }

    public boolean pause() {
        if (!running.get()) return false;
        pauseRequested = true;
        message = "正在完成当前并发批次（最多" + FETCH_PARALLELISM + "只），随后暂停";
        return true;
    }

    public synchronized boolean resumeAsync() {
        if (running.get() || !paused || cursor >= queue.size()) return false;
        pauseRequested = false;
        paused = false;
        finishTime = null;
        if (!running.compareAndSet(false, true)) return false;
        message = "评分日市值回填已继续";
        executor.submit(this::executeQueue);
        return true;
    }

    private void executeQueue() {
        try {
            while (cursor < queue.size() && !pauseRequested) {
                int end = Math.min(queue.size(), cursor + FETCH_PARALLELISM);
                List<QuantSecurityEntity> batch = new ArrayList<>(queue.subList(cursor, end));
                cursor = end;
                currentSymbol = batch.stream().map(QuantSecurityEntity::getSymbol)
                        .filter(StringUtils::isNotBlank).reduce((left, right) -> left + ", " + right).orElse(null);
                message = "正在并行回填" + batch.size() + "只标的（并发" + FETCH_PARALLELISM + "）";
                List<Callable<BackfillResult>> tasks = new ArrayList<>();
                for (QuantSecurityEntity security : batch) {
                    tasks.add(() -> syncOne(security));
                }
                processBatch(batch, tasks);
                yieldForInteractiveRequests();
            }
            if (pauseRequested && cursor < queue.size()) {
                paused = true;
                message = "评分日市值回填已暂停，可继续或重试失败标的";
            } else {
                paused = false;
                message = "评分日市值回填完成：成功" + successCount + "只，可重试失败" + failedCount
                        + "只，跳过" + skippedCount + "只，写入/更新" + writtenRows + "行；请手动刷新覆盖统计";
            }
        } finally {
            currentSymbol = null;
            finishTime = LocalDateTime.now().withNano(0);
            running.set(false);
            markCoveragePending(LocalDate.now().minusYears(7), LocalDate.now());
        }
    }

    private void yieldForInteractiveRequests() {
        if (pauseRequested) return;
        try {
            Thread.sleep(INTER_BATCH_YIELD_MILLIS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            pauseRequested = true;
        }
    }

    private int upsertOnce(List<QuantSecurityMarketCapSnapshotEntity> rows) {
        try {
            return marketCapSnapshotDao.upsertBatch(rows);
        } catch (RuntimeException exception) {
            // 通信超时后无法判断原 SQL 是否仍在 MySQL 执行；同轮立即重放会形成并发重复写入。
            // 保留为可重试失败，待当前队列完成后由“重试失败”单独处理。
            throw exception;
        }
    }

    private boolean isTransientDatabaseFailure(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            String name = current.getClass().getName().toLowerCase();
            String detail = StringUtils.defaultString(current.getMessage()).toLowerCase();
            if (name.contains("communicationsexception") || name.contains("sockettimeoutexception")
                    || name.contains("sqltransientconnectionexception")
                    || detail.contains("communications link failure") || detail.contains("read timed out")
                    || detail.contains("connection reset") || detail.contains("connection is closed")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void processBatch(List<QuantSecurityEntity> batch, List<Callable<BackfillResult>> tasks) {
        List<Future<BackfillResult>> futures;
        try {
            futures = workerExecutor.invokeAll(tasks, BATCH_TIMEOUT_MINUTES, TimeUnit.MINUTES);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            pauseRequested = true;
            for (QuantSecurityEntity security : batch) {
                acceptResult(BackfillResult.failed(security, "回填线程被中断，可稍后重试"));
            }
            return;
        }
        for (int index = 0; index < futures.size(); index++) {
            QuantSecurityEntity security = batch.get(index);
            Future<BackfillResult> future = futures.get(index);
            try {
                acceptResult(future.isCancelled()
                        ? BackfillResult.failed(security, "单批回填超过" + BATCH_TIMEOUT_MINUTES + "分钟，已取消")
                        : future.get());
            } catch (CancellationException exception) {
                acceptResult(BackfillResult.failed(security, "回填请求已取消，可稍后重试"));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                pauseRequested = true;
                acceptResult(BackfillResult.failed(security, "回填线程被中断，可稍后重试"));
            } catch (ExecutionException exception) {
                Throwable cause = exception.getCause();
                acceptResult(BackfillResult.failed(security, cause == null
                        ? exception.getClass().getSimpleName()
                        : summarizeFailure(cause)));
            }
        }
    }

    private BackfillResult syncOne(QuantSecurityEntity security) {
        try {
            LocalDate endDate = LocalDate.now();
            LocalDate earliestMissing = marketCapSnapshotDao.selectEarliestMissingTradeDate(
                    security.getSecurityId(), endDate.minusYears(7), endDate);
            if (earliestMissing == null) return BackfillResult.succeeded(security, 0);
            return BackfillResult.succeeded(security,
                    syncSecurity(security, requestedCount, false, earliestMissing));
        } catch (RuntimeException exception) {
            String summary = summarizeFailure(exception);
            return isRetryableBackfillFailure(exception)
                    ? BackfillResult.failed(security, summary)
                    : BackfillResult.skipped(security, summary);
        }
    }

    private String summarizeFailure(Throwable throwable) {
        if (throwable == null) return "未知错误";
        if (isTransientDatabaseFailure(throwable)) {
            Throwable root = throwable;
            while (root.getCause() != null) root = root.getCause();
            return "数据库批量写入通信异常（未立即重放，已加入可重试列表）："
                    + StringUtils.abbreviate(StringUtils.defaultIfBlank(
                    root.getMessage(), root.getClass().getSimpleName()), 260);
        }
        return StringUtils.abbreviate(StringUtils.defaultIfBlank(
                throwable.getMessage(), throwable.getClass().getSimpleName()), 500);
    }

    private void acceptResult(BackfillResult result) {
        processedCount++;
        if (result.error == null) {
            successCount++;
            writtenRows += result.affectedRows;
            return;
        }
        if (result.skipped) {
            skippedCount++;
            rememberSkip(result.security == null ? null : result.security.getSymbol(), result.error);
        } else {
            failedCount++;
            failedSecurities.add(result.security);
            lastError = result.error;
            rememberFailure(result.security == null ? null : result.security.getSymbol(), result.error);
        }
    }

    public QuantMarketCapBackfillStatusVO getStatus() {
        QuantMarketCapBackfillStatusVO result = new QuantMarketCapBackfillStatusVO();
        result.setRunning(running.get());
        result.setPauseRequested(pauseRequested);
        result.setPaused(paused);
        result.setCanResume(paused && cursor < queue.size());
        result.setCanRetry(!running.get() && !(paused && cursor < queue.size()) && !failedSecurities.isEmpty());
        result.setRequestedCount(requestedCount);
        result.setTotalCount(totalCount);
        result.setProcessedCount(processedCount);
        result.setSuccessCount(successCount);
        result.setFailedCount(failedCount);
        result.setRetryableFailureCount(failedCount);
        result.setSkippedCount(skippedCount);
        result.setWrittenRows(writtenRows);
        result.setProgressPct(totalCount <= 0 ? 0 : Math.min(100,
                BigDecimal.valueOf(processedCount).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(totalCount), 0, RoundingMode.DOWN).intValue()));
        result.setCurrentSymbol(currentSymbol);
        result.setMessage(message);
        result.setLastError(lastError);
        result.setStartTime(startTime);
        result.setFinishTime(finishTime);
        synchronized (recentFailures) {
            recentFailures.forEach((symbol, reason) -> result.getRecentFailures().add(symbol + "：" + reason));
        }
        synchronized (recentSkips) {
            recentSkips.forEach((symbol, reason) -> result.getRecentSkips().add(symbol + "：" + reason));
        }
        result.setCoverage(cachedCoverage);
        return result;
    }

    public QuantMarketCapCoverageVO coverage(LocalDate startDate, LocalDate endDate) {
        LocalDate safeEnd = endDate == null ? LocalDate.now() : endDate;
        LocalDate safeStart = startDate == null ? safeEnd.minusYears(7) : startDate;
        QuantMarketCapCoverageVO result = new QuantMarketCapCoverageVO();
        try {
            marketCapSnapshotDao.probeTable();
        } catch (RuntimeException exception) {
            log.warn("评分日市值覆盖统计无法访问快照表，区间 {} 至 {}", safeStart, safeEnd, exception);
            result.setTableReady(false);
            result.setMessage("评分日市值表未就绪，请先人工执行独立 SQL 升级文件");
            return finalizeCoverage(result, safeStart, safeEnd);
        }

        try {
            QuantMarketCapCoverageVO required = marketCapSnapshotDao.selectRequiredCoverage(safeStart, safeEnd);
            result = required == null ? new QuantMarketCapCoverageVO() : required;
            result.setTableReady(true);
        } catch (RuntimeException exception) {
            log.error("评分日市值覆盖统计分母查询失败，区间 {} 至 {}", safeStart, safeEnd, exception);
            result.setTableReady(true);
            result.setMessage("评分日市值覆盖基础统计暂时不可用，请稍后刷新");
            return finalizeCoverage(result, safeStart, safeEnd);
        }

        try {
            QuantMarketCapCoverageVO reliable = marketCapSnapshotDao.selectReliableCoverage(safeStart, safeEnd);
            if (reliable != null) {
                result.setReliableObservationCount(reliable.getReliableObservationCount());
                result.setCoveredSecurityCount(reliable.getCoveredSecurityCount());
                result.setSupportedReliableObservationCount(reliable.getSupportedReliableObservationCount());
                result.setSupportedCoveredSecurityCount(reliable.getSupportedCoveredSecurityCount());
                result.setLatestBusinessDate(reliable.getLatestBusinessDate());
            }
        } catch (RuntimeException exception) {
            log.error("评分日市值可靠覆盖查询失败，区间 {} 至 {}", safeStart, safeEnd, exception);
            result.setMessage("评分日观察总量已统计，但可靠覆盖统计暂时不可用，请稍后刷新");
            return finalizeCoverage(result, safeStart, safeEnd);
        }

        try {
            result.setUnreliableSnapshotCount(marketCapSnapshotDao.countUnreliable(safeStart, safeEnd));
        } catch (RuntimeException exception) {
            log.warn("评分日市值异常快照计数失败，区间 {} 至 {}", safeStart, safeEnd, exception);
            result.setMessage("可靠覆盖已统计；异常快照数量暂时不可用");
        }
        return finalizeCoverage(result, safeStart, safeEnd);
    }

    public QuantMarketCapCoverageVO coverageStatus(LocalDate startDate, LocalDate endDate, boolean refresh) {
        LocalDate safeEnd = endDate == null ? LocalDate.now() : endDate;
        LocalDate safeStart = startDate == null ? safeEnd.minusYears(7) : startDate;
        if (refresh) scheduleCoverageRefresh(safeStart, safeEnd);
        QuantMarketCapCoverageVO current = cachedCoverage;
        if (current != null) return current;

        QuantMarketCapCoverageVO pending = new QuantMarketCapCoverageVO();
        pending.setTableReady(true);
        pending.setRangeStart(safeStart);
        pending.setRangeEnd(safeEnd);
        pending.setMessage("尚未计算评分日市值覆盖，请点击刷新");
        cachedCoverage = pending;
        return pending;
    }

    private void scheduleCoverageRefresh(LocalDate startDate, LocalDate endDate) {
        if (running.get() || !coverageRefreshRunning.compareAndSet(false, true)) return;
        QuantMarketCapCoverageVO pending = cachedCoverage;
        if (pending == null || !startDate.equals(pending.getRangeStart()) || !endDate.equals(pending.getRangeEnd())) {
            pending = new QuantMarketCapCoverageVO();
            pending.setTableReady(true);
            pending.setRangeStart(startDate);
            pending.setRangeEnd(endDate);
        }
        pending.setCalculating(true);
        pending.setMessage("正在后台计算七年市值覆盖，完成后页面会自动更新，请勿重复点击");
        cachedCoverage = pending;
        try {
            coverageExecutor.submit(() -> {
                try {
                    coverage(startDate, endDate);
                } finally {
                    coverageRefreshRunning.set(false);
                    QuantMarketCapCoverageVO result = cachedCoverage;
                    if (result != null) result.setCalculating(false);
                }
            });
        } catch (RuntimeException exception) {
            log.error("评分日市值覆盖后台任务提交失败，区间 {} 至 {}", startDate, endDate, exception);
            coverageRefreshRunning.set(false);
            pending.setCalculating(false);
            pending.setMessage("覆盖统计任务启动失败，请稍后重试");
        }
    }

    private QuantMarketCapCoverageVO finalizeCoverage(
            QuantMarketCapCoverageVO result, LocalDate safeStart, LocalDate safeEnd) {
        result.setRangeStart(safeStart);
        result.setRangeEnd(safeEnd);
        long required = value(result.getRequiredObservationCount());
        long reliable = value(result.getReliableObservationCount());
        result.setRequiredObservationCount(required);
        result.setReliableObservationCount(reliable);
        result.setMissingObservationCount(Math.max(0L, required - reliable));
        result.setRequiredSecurityCount(value(result.getRequiredSecurityCount()));
        result.setCoveredSecurityCount(value(result.getCoveredSecurityCount()));
        result.setUnreliableSnapshotCount(value(result.getUnreliableSnapshotCount()));
        result.setConflictCount(0L); // 唯一键从存储层阻断同证券同日冲突。
        result.setCoveragePct(required <= 0 ? BigDecimal.ZERO.setScale(2)
                : BigDecimal.valueOf(reliable).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(required), 2, RoundingMode.HALF_UP));
        long supportedRequired = value(result.getSupportedRequiredObservationCount());
        long supportedReliable = value(result.getSupportedReliableObservationCount());
        result.setSupportedRequiredObservationCount(supportedRequired);
        result.setSupportedReliableObservationCount(supportedReliable);
        result.setSupportedMissingObservationCount(Math.max(0L, supportedRequired - supportedReliable));
        result.setSupportedRequiredSecurityCount(value(result.getSupportedRequiredSecurityCount()));
        result.setSupportedCoveredSecurityCount(value(result.getSupportedCoveredSecurityCount()));
        result.setSupportedCoveragePct(supportedRequired <= 0 ? BigDecimal.ZERO.setScale(2)
                : BigDecimal.valueOf(supportedReliable).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(supportedRequired), 2, RoundingMode.HALF_UP));
        if (result.isTableReady() && StringUtils.isBlank(result.getMessage())) {
            result.setMessage(required <= 0 ? "所选区间没有股票日K观察"
                    : "全市场可靠覆盖" + result.getCoveragePct() + "%；当前数据源支持范围覆盖"
                    + result.getSupportedCoveragePct() + "%");
        }
        result.setCalculating(false);
        result.setRefreshedAt(LocalDateTime.now().withNano(0));
        cachedCoverage = result;
        return result;
    }

    private void markCoverageReady(LocalDate startDate, LocalDate endDate) {
        QuantMarketCapCoverageVO coverage = cachedCoverage;
        if (coverage != null && coverage.isTableReady()) return;
        coverage = new QuantMarketCapCoverageVO();
        coverage.setTableReady(true);
        coverage.setRangeStart(startDate);
        coverage.setRangeEnd(endDate);
        coverage.setCoveragePct(BigDecimal.ZERO.setScale(2));
        coverage.setSupportedCoveragePct(BigDecimal.ZERO.setScale(2));
        coverage.setMessage("评分日市值表已就绪，回填完成后刷新覆盖统计");
        cachedCoverage = coverage;
    }

    private void markCoveragePending(LocalDate startDate, LocalDate endDate) {
        QuantMarketCapCoverageVO coverage = cachedCoverage;
        if (coverage == null) coverage = new QuantMarketCapCoverageVO();
        coverage.setTableReady(true);
        coverage.setRangeStart(startDate);
        coverage.setRangeEnd(endDate);
        coverage.setCalculating(false);
        coverage.setMessage("回填已结束，请点击刷新后重新计算覆盖统计");
        cachedCoverage = coverage;
    }

    private void ensureTableReady() {
        try {
            marketCapSnapshotDao.probeTable();
        } catch (RuntimeException exception) {
            throw new BusinessException("评分日市值表未就绪，请先人工执行20261029独立SQL升级文件");
        }
    }

    private void rememberFailure(String symbol, String reason) {
        synchronized (recentFailures) {
            recentFailures.put(StringUtils.defaultIfBlank(symbol, "UNKNOWN"),
                    StringUtils.abbreviate(StringUtils.defaultIfBlank(reason, "未知错误"), 500));
            while (recentFailures.size() > FAILURE_MEMORY_LIMIT) {
                String first = recentFailures.keySet().iterator().next();
                recentFailures.remove(first);
            }
        }
    }

    private void rememberSkip(String symbol, String reason) {
        synchronized (recentSkips) {
            recentSkips.put(StringUtils.defaultIfBlank(symbol, "UNKNOWN"),
                    StringUtils.abbreviate(StringUtils.defaultIfBlank(reason, "不可重试"), 500));
            while (recentSkips.size() > FAILURE_MEMORY_LIMIT) {
                String first = recentSkips.keySet().iterator().next();
                recentSkips.remove(first);
            }
        }
    }

    private boolean isUnsupportedMarketCapSecurity(QuantSecurityEntity security) {
        if (security == null) return false;
        return "BJ".equalsIgnoreCase(StringUtils.trimToEmpty(security.getMarket()))
                || StringUtils.endsWithIgnoreCase(StringUtils.trimToEmpty(security.getSymbol()), ".BJ");
    }

    private String unsupportedReason(QuantSecurityEntity security) {
        return "数据源暂不支持北交所历史股本；保留在全市场覆盖分母，不使用当前股本倒填";
    }

    private boolean isRetryableBackfillFailure(Throwable throwable) {
        if (isTransientDatabaseFailure(throwable)) return true;
        Throwable current = throwable;
        StringBuilder details = new StringBuilder();
        while (current != null) {
            details.append(' ').append(StringUtils.defaultString(current.getMessage()).toLowerCase());
            current = current.getCause();
        }
        String detail = details.toString();
        if (detail.contains("未形成可靠市值") || detail.contains("未返回可靠")
                || detail.contains("历史股本为空") || detail.contains("数据源暂不支持")
                || detail.contains("unsupported") || detail.contains("no data")) return false;
        return detail.contains("timeout") || detail.contains("timed out") || detail.contains("代理")
                || detail.contains("proxy") || detail.contains("connection") || detail.contains("熔断")
                || detail.contains("temporar") || detail.contains("unavailable")
                || detail.contains("无法连接") || detail.contains("网络") || detail.contains("reset")
                || detail.contains("refused") || detail.contains("502") || detail.contains("503")
                || detail.contains("504");
    }

    private long value(Long value) {
        return value == null ? 0L : value;
    }

    private int marketPriority(QuantSecurityEntity security) {
        String market = security == null ? null : security.getMarket();
        if ("SH".equalsIgnoreCase(market) || "SZ".equalsIgnoreCase(market)) return 0;
        if ("BJ".equalsIgnoreCase(market)) return 1;
        return 2;
    }

    @PreDestroy
    public void destroy() {
        pauseRequested = true;
        executor.shutdownNow();
        workerExecutor.shutdownNow();
        coverageExecutor.shutdownNow();
    }

    private static class BackfillResult {
        private final QuantSecurityEntity security;
        private final int affectedRows;
        private final String error;
        private final boolean skipped;

        private BackfillResult(QuantSecurityEntity security, int affectedRows, String error, boolean skipped) {
            this.security = security;
            this.affectedRows = affectedRows;
            this.error = error;
            this.skipped = skipped;
        }

        private static BackfillResult succeeded(QuantSecurityEntity security, int affectedRows) {
            return new BackfillResult(security, affectedRows, null, false);
        }

        private static BackfillResult failed(QuantSecurityEntity security, String error) {
            return new BackfillResult(security, 0, StringUtils.defaultIfBlank(error, "未知错误"), false);
        }

        private static BackfillResult skipped(QuantSecurityEntity security, String error) {
            return new BackfillResult(security, 0, StringUtils.defaultIfBlank(error, "不可重试"), true);
        }
    }

    List<QuantSecurityMarketCapSnapshotEntity> convert(Long securityId, QuantMarketCapHistoryDTO history) {
        List<QuantSecurityMarketCapSnapshotEntity> result = new ArrayList<>();
        if (securityId == null || history == null || history.getItems() == null) return result;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        for (QuantMarketCapHistoryDTO.MarketCapItem item : history.getItems()) {
            if (item == null || item.getTradeDate() == null || item.getShareEffectiveDate() == null
                    || item.getShareEffectiveDate().isAfter(item.getTradeDate())
                    || !"RAW".equalsIgnoreCase(StringUtils.trimToEmpty(item.getPriceBasis()))
                    || item.getTotalShares() == null || item.getTotalShares().signum() <= 0
                    || item.getRawClosePrice() == null || item.getRawClosePrice().signum() <= 0
                    || item.getTotalMarketValue() == null || item.getTotalMarketValue().signum() <= 0) continue;
            QuantSecurityMarketCapSnapshotEntity row = new QuantSecurityMarketCapSnapshotEntity();
            row.setSecurityId(securityId);
            row.setTradeDate(item.getTradeDate());
            row.setShareEffectiveDate(item.getShareEffectiveDate());
            row.setTotalShares(item.getTotalShares());
            row.setFloatShares(item.getFloatShares());
            row.setRawClosePrice(item.getRawClosePrice());
            row.setTotalMarketValue(item.getTotalMarketValue());
            row.setFloatMarketValue(item.getFloatMarketValue());
            row.setDataSource(StringUtils.defaultIfBlank(history.getSource(), "AKShare"));
            row.setPriceBasis("RAW");
            row.setReliableFlag(Boolean.TRUE.equals(item.getReliableFlag())
                    && item.getFloatShares() != null && item.getFloatShares().signum() > 0
                    && item.getFloatMarketValue() != null && item.getFloatMarketValue().signum() > 0);
            row.setQualityMessage(item.getQualityMessage());
            row.setSourceFetchTime(now);
            row.setCreateTime(now);
            row.setUpdateTime(now);
            result.add(row);
        }
        return result;
    }
}
