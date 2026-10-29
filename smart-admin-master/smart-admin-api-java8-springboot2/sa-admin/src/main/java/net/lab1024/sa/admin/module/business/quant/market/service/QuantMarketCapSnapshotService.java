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
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** 手动触发的评分日市值持久化；不会跟随日K同步自动执行。 */
@Service
public class QuantMarketCapSnapshotService {
    private static final int UPSERT_BATCH_SIZE = 300;
    private static final int FAILURE_MEMORY_LIMIT = 20;
    private static final long REQUEST_INTERVAL_MILLIS = 350L;

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantSecurityMarketCapSnapshotDao marketCapSnapshotDao;
    @Resource
    private AkshareSecurityDataClient akshareSecurityDataClient;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-market-cap-backfill");
        thread.setDaemon(true);
        return thread;
    });
    private final List<QuantSecurityEntity> queue = new ArrayList<>();
    private final List<QuantSecurityEntity> failedSecurities = new ArrayList<>();
    private final LinkedHashMap<String, String> recentFailures = new LinkedHashMap<>();
    private volatile boolean pauseRequested;
    private volatile boolean paused;
    private volatile int requestedCount = 1500;
    private volatile int cursor;
    private volatile int totalCount;
    private volatile int processedCount;
    private volatile int successCount;
    private volatile int failedCount;
    private volatile int writtenRows;
    private volatile String currentSymbol;
    private volatile String message = "尚未执行评分日市值回填";
    private volatile String lastError;
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;
    private volatile QuantMarketCapCoverageVO cachedCoverage;
    private volatile long coverageCacheTimeMillis;

    public int syncSecurity(Long securityId, Integer count, boolean forceRefresh) {
        QuantSecurityEntity security = securityId == null ? null : securityDao.selectById(securityId);
        if (security == null || !"STOCK".equalsIgnoreCase(security.getSecurityType())) {
            throw new BusinessException("仅支持同步已存在的股票市值历史");
        }
        return syncSecurity(security, count, forceRefresh);
    }

    private int syncSecurity(QuantSecurityEntity security, Integer count, boolean forceRefresh) {
        int safeCount = Math.max(1, Math.min(count == null ? 1500 : count, 5000));
        QuantMarketCapHistoryDTO history = akshareSecurityDataClient.getMarketCapHistory(
                security.getSymbol(), safeCount, forceRefresh);
        List<QuantSecurityMarketCapSnapshotEntity> rows = convert(security.getSecurityId(), history);
        if (rows.isEmpty()) throw new BusinessException("数据源未返回可靠的评分日市值快照");
        int affected = 0;
        for (int from = 0; from < rows.size(); from += UPSERT_BATCH_SIZE) {
            affected += marketCapSnapshotDao.upsertBatch(
                    rows.subList(from, Math.min(rows.size(), from + UPSERT_BATCH_SIZE)));
        }
        return affected;
    }

    public synchronized boolean startAsync(Integer count) {
        if (running.get() || paused) return false;
        ensureTableReady();
        LocalDate endDate = LocalDate.now();
        List<QuantSecurityEntity> securities = securityDao.selectHistoricalValidationUniverse(
                "STOCK", endDate.minusYears(7), endDate, "forward");
        return startQueue(securities, count, false);
    }

    public synchronized boolean retryFailedAsync() {
        if (running.get() || (paused && cursor < queue.size()) || failedSecurities.isEmpty()) return false;
        return startQueue(new ArrayList<>(failedSecurities), requestedCount, true);
    }

    private boolean startQueue(List<QuantSecurityEntity> candidates, Integer count, boolean retry) {
        queue.clear();
        if (candidates != null) queue.addAll(candidates);
        requestedCount = Math.max(1, Math.min(count == null ? 1500 : count, 5000));
        cursor = 0;
        totalCount = queue.size();
        processedCount = 0;
        successCount = 0;
        failedCount = 0;
        writtenRows = 0;
        currentSymbol = null;
        lastError = null;
        pauseRequested = false;
        paused = false;
        startTime = LocalDateTime.now().withNano(0);
        finishTime = null;
        failedSecurities.clear();
        recentFailures.clear();
        if (queue.isEmpty()) {
            message = retry ? "没有可重试的市值回填失败标的" : "验证区间没有股票可回填";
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
        message = "正在完成当前标的，随后暂停";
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
                QuantSecurityEntity security = queue.get(cursor);
                currentSymbol = security.getSymbol();
                message = "正在回填 " + StringUtils.defaultIfBlank(security.getSecurityName(), currentSymbol)
                        + "（" + currentSymbol + "）";
                try {
                    int affected = syncSecurity(security, requestedCount, false);
                    writtenRows += affected;
                    successCount++;
                } catch (RuntimeException exception) {
                    failedCount++;
                    failedSecurities.add(security);
                    lastError = StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName());
                    rememberFailure(currentSymbol, lastError);
                }
                cursor++;
                processedCount++;
                if (!pauseRequested) sleep(REQUEST_INTERVAL_MILLIS);
            }
            if (pauseRequested && cursor < queue.size()) {
                paused = true;
                message = "评分日市值回填已暂停，可继续或重试失败标的";
            } else {
                paused = false;
                message = "评分日市值回填完成：成功" + successCount + "只，失败" + failedCount
                        + "只，写入/更新" + writtenRows + "行";
            }
        } finally {
            currentSymbol = null;
            finishTime = LocalDateTime.now().withNano(0);
            running.set(false);
            cachedCoverage = coverage(LocalDate.now().minusYears(7), LocalDate.now());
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
        QuantMarketCapCoverageVO coverage = cachedCoverage;
        if (!running.get() && (coverage == null || !coverage.isTableReady()
                || System.currentTimeMillis() - coverageCacheTimeMillis > 30_000L)) {
            coverage = coverage(LocalDate.now().minusYears(7), LocalDate.now());
        }
        result.setCoverage(coverage);
        return result;
    }

    public QuantMarketCapCoverageVO coverage(LocalDate startDate, LocalDate endDate) {
        LocalDate safeEnd = endDate == null ? LocalDate.now() : endDate;
        LocalDate safeStart = startDate == null ? safeEnd.minusYears(7) : startDate;
        QuantMarketCapCoverageVO result;
        try {
            marketCapSnapshotDao.probeTable();
            result = marketCapSnapshotDao.selectCoverage(safeStart, safeEnd);
            if (result == null) result = new QuantMarketCapCoverageVO();
            result.setTableReady(true);
            result.setUnreliableSnapshotCount(marketCapSnapshotDao.countUnreliable(safeStart, safeEnd));
        } catch (RuntimeException exception) {
            result = new QuantMarketCapCoverageVO();
            result.setTableReady(false);
            result.setMessage("评分日市值表未就绪，请先人工执行独立 SQL 升级文件");
        }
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
        if (result.isTableReady()) {
            result.setMessage(required <= 0 ? "所选区间没有股票日K观察"
                    : "可靠评分日市值覆盖" + result.getCoveragePct() + "%真实日K观察");
        }
        cachedCoverage = result;
        coverageCacheTimeMillis = System.currentTimeMillis();
        return result;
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
            recentFailures.put(StringUtils.defaultIfBlank(symbol, "UNKNOWN"), reason);
            while (recentFailures.size() > FAILURE_MEMORY_LIMIT) {
                String first = recentFailures.keySet().iterator().next();
                recentFailures.remove(first);
            }
        }
    }

    private long value(Long value) {
        return value == null ? 0L : value;
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            pauseRequested = true;
        }
    }

    @PreDestroy
    public void destroy() {
        pauseRequested = true;
        executor.shutdownNow();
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
