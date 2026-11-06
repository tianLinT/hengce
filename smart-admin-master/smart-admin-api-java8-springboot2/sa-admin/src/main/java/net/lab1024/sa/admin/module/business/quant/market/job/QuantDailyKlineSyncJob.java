package net.lab1024.sa.admin.module.business.quant.market.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantDataQualityStatus;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncDetailDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineFetchResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncDetailEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineBatchSyncStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.base.module.support.job.core.SmartJob;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

@Slf4j
@Service
public class QuantDailyKlineSyncJob implements SmartJob {

    private static final int RECENT_FAILED_RETRY_LIMIT = 5000;
    private static final int AUTO_RETRY_LIMIT = 1000;
    /** Keep database upserts stable on the multi-million-row daily quote table. */
    private static final int SYNC_PARALLELISM = 3;
    private static final int SYNC_BATCH_SIZE = 40;
    private static final int FULL_SYNC_BATCH_SIZE = 4;
    private static final int RETRY_SYNC_BATCH_SIZE = 3;
    private long autoRetryCooldownMillis = 65_000L;
    private long fetchBatchTimeoutMillis = TimeUnit.SECONDS.toMillis(120);

    @Resource private QuantSecurityDao quantSecurityDao;
    @Resource private QuantMarketService quantMarketService;
    @Resource private QuantDataQualityDao quantDataQualityDao;
    @Resource private QuantDataQualityService quantDataQualityService;
    @Resource private QuantKlineSyncTaskDao taskDao;
    @Resource private QuantKlineSyncDetailDao detailDao;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService syncWorkerExecutor = Executors.newFixedThreadPool(SYNC_PARALLELISM, runnable -> {
        Thread thread = new Thread(runnable, "quant-kline-sync-worker");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean running;
    private volatile boolean stopRequested;
    private volatile Long currentTaskId;

    @PostConstruct
    public void recoverInterruptedTasks() {
        List<QuantKlineSyncTaskEntity> interrupted = taskDao.selectList(new LambdaQueryWrapper<QuantKlineSyncTaskEntity>()
                .eq(QuantKlineSyncTaskEntity::getTaskStatus, "RUNNING"));
        for (QuantKlineSyncTaskEntity task : interrupted) {
            markRunningDetailsInterrupted(task.getTaskId());
            task.setTaskStatus("PAUSED");
            task.setFinishTime(LocalDateTime.now());
            task.setCurrentSecurity(null);
            task.setMessage("服务重启，原同步任务已中断；重试功能会自动合并中断标的和质量不完整标的");
            taskDao.updateById(task);
        }
    }

    @Override
    public String run(String param) {
        synchronized (this) {
            if (running) return "日K批量同步正在执行中";
            running = true;
            currentTaskId = createTask("INCREMENTAL", parseCount(param));
        }
        return execute(currentTaskId, false);
    }

    public synchronized boolean startAsync(int count) {
        return startAsync(count, false);
    }

    public synchronized boolean startRetryAsync() {
        return startAsync(QuantKlineSyncConstants.FULL_HISTORY_COUNT, true);
    }

    private synchronized boolean startAsync(int count, boolean retryOnly) {
        if (running) return false;
        running = true;
        stopRequested = false;
        int safeCount = Math.max(1, Math.min(10000, count));
        String type = retryOnly ? "RETRY_INCOMPLETE"
                : safeCount >= QuantKlineSyncConstants.FULL_HISTORY_COUNT ? "FULL" : "INCREMENTAL";
        currentTaskId = createTask(type, safeCount);
        Long taskId = currentTaskId;
        executor.submit(() -> execute(taskId, retryOnly));
        return true;
    }

    /** Requests a graceful pause; the active batch is allowed to finish. */
    public synchronized boolean stop() {
        if (!running) return false;
        stopRequested = true;
        return true;
    }

    public KlineBatchSyncStatusVO getStatus() {
        QuantKlineSyncTaskEntity task = currentTaskId == null ? latestTask() : taskDao.selectById(currentTaskId);
        KlineBatchSyncStatusVO status = new KlineBatchSyncStatusVO();
        if (task == null) {
            status.setRunning(false);
            status.setTotal(0);
            status.setProcessed(0);
            status.setSuccess(0);
            status.setFailed(0);
            status.setSkipped(0);
            status.setPending(0);
            status.setEstimatedRemainingSeconds(0L);
            status.setMessage("尚未执行批量同步");
            return status;
        }
        status.setTaskId(task.getTaskId());
        status.setTaskType(task.getTaskType());
        status.setRunning(running && task.getTaskId().equals(currentTaskId));
        status.setTotal(value(task.getTotalCount()));
        status.setProcessed(value(task.getCompletedCount()));
        status.setSuccess(value(task.getSuccessCount()));
        status.setFailed(value(task.getFailedCount()));
        status.setSkipped(value(task.getSkippedCount()));
        status.setPending(Math.max(0, value(task.getTotalCount()) - value(task.getCompletedCount())));
        status.setEstimatedRemainingSeconds(estimateRemaining(task));
        status.setCurrentSecurity(task.getCurrentSecurity());
        status.setMessage(task.getMessage());
        status.setStartTime(task.getStartTime());
        status.setFinishTime(task.getFinishTime());
        return status;
    }

    public List<QuantKlineSyncTaskEntity> listTasks(int limit) {
        return taskDao.selectList(new LambdaQueryWrapper<QuantKlineSyncTaskEntity>()
                .orderByDesc(QuantKlineSyncTaskEntity::getTaskId)
                .last("LIMIT " + Math.max(1, Math.min(100, limit))));
    }

    public List<QuantKlineSyncDetailEntity> listDetails(Long taskId) {
        List<QuantKlineSyncDetailEntity> details = detailDao.selectList(new LambdaQueryWrapper<QuantKlineSyncDetailEntity>()
                .eq(QuantKlineSyncDetailEntity::getTaskId, taskId)
                .orderByAsc(QuantKlineSyncDetailEntity::getDetailId));
        if (details != null) {
            for (QuantKlineSyncDetailEntity detail : details) {
                detail.setRetrySuggestion(retrySuggestion(detail));
            }
        }
        return details;
    }

    /** 将数据源/数据库原始异常翻译成可执行的重试建议，供标的中心直接展示。 */
    static String retrySuggestion(QuantKlineSyncDetailEntity detail) {
        if (detail == null || "SUCCESS".equalsIgnoreCase(detail.getSyncResult())) return "无需重试";
        String raw = detail == null || detail.getErrorMessage() == null ? "" : detail.getErrorMessage();
        String text = raw.toLowerCase(java.util.Locale.ROOT);
        if (text.contains("429") || text.contains("too many requests") || raw.contains("限流") || raw.contains("频率")) {
            return "数据源限流：等待冷却后再重试，建议降低并发或分批执行。";
        }
        if (text.contains("timeout") || text.contains("timed out") || text.contains("socket") || raw.contains("超时")) {
            return "请求超时：先检查 AKShare/网络健康，稍后重试该标的。";
        }
        if (text.contains("unknown column") || text.contains("column") && text.contains("field list")
                || raw.contains("字段不存在") || raw.contains("字段变化")) {
            return "字段变化：先更新数据源适配或执行对应数据库升级，再重试。";
        }
        if (text.contains("communications link failure") || text.contains("connection refused")
                || text.contains("connection reset") || text.contains("mysql") || raw.contains("数据库")) {
            return "数据库连接异常：检查 MySQL/连接池后，再重试失败标的。";
        }
        if (text.contains("empty") || text.contains("no data") || text.contains("not found")
                || raw.contains("无覆盖") || raw.contains("没有数据") || raw.contains("未找到")) {
            return "暂无有效行情：核对标的代码、上市状态和数据源覆盖，确认后再重试。";
        }
        if (raw.trim().isEmpty()) return "失败原因为空：先检查数据源健康，再重试该标的。";
        return "可重试：保留原始错误并继续下一标的；连续失败时检查数据源健康和代码覆盖。";
    }

    private String execute(Long taskId, boolean retryOnly) {
        QuantKlineSyncTaskEntity task = taskDao.selectById(taskId);
        if (task == null) {
            log.warn("日K同步任务不存在，taskId={}", taskId);
            return "同步任务不存在";
        }
        int count;
        List<QuantSecurityEntity> securities;
        Map<Long, Integer> requestCounts = Collections.emptyMap();
        try {
            count = task.getTargetCount();
            LambdaQueryWrapper<QuantSecurityEntity> securityQuery = new LambdaQueryWrapper<QuantSecurityEntity>()
                    .eq(QuantSecurityEntity::getDeletedFlag, false)
                    .eq(QuantSecurityEntity::getListedFlag, true);
            if ("INCREMENTAL".equals(task.getTaskType())) {
                // 每日增量同时维护独立概念板块；完整历史和质量重试仍只处理原证券池，
                // 避免把506个板块加入耗时的1500根全量回填。
                securityQuery.in(QuantSecurityEntity::getSecurityType, "STOCK", "ETF", "INDEX", "CONCEPT");
            } else {
                securityQuery.in(QuantSecurityEntity::getSecurityType, "STOCK", "ETF", "INDEX");
            }
            securityQuery.orderByAsc(QuantSecurityEntity::getSecurityId);
            List<QuantSecurityEntity> all = quantSecurityDao.selectList(securityQuery);
            TaskSelection selection = selectTaskSecurities(all, count, retryOnly);
            securities = selection.securities;
            requestCounts = selection.requestCounts;
            task.setTotalCount(securities.size());
            task.setSkippedCount(all.size() - securities.size());
            task.setMessage(taskLabel(task.getTaskType()) + (retryOnly
                    ? "进行中（按缺口类型请求5-1500根，历史天然不足不重试）"
                    : "进行中（AKShare优先，目标每只" + count + "根）"));
            taskDao.updateById(task);
            // 交易日历和证券清单已在任务开始阶段准备好，批量拉取时不再逐只查询。
            quantMarketService.prepareDailyKlineSyncCalendar();
        } catch (RuntimeException exception) {
            markPreparationFailure(task, exception);
            return task.getMessage();
        }

        boolean interrupted = false;
        int autoRetryRecovered = 0;
        List<DeferredRetry> deferredRetries = new ArrayList<>();
        try {
            int batchSize = retryOnly ? RETRY_SYNC_BATCH_SIZE
                    : count >= QuantKlineSyncConstants.FULL_HISTORY_COUNT
                    ? FULL_SYNC_BATCH_SIZE : SYNC_BATCH_SIZE;
            for (int from = 0; from < securities.size() && !interrupted && !stopRequested; from += batchSize) {
                int to = Math.min(securities.size(), from + batchSize);
                task.setCurrentSecurity(securities.get(from).getSecurityName() + " " + securities.get(from).getSymbol());
                taskDao.updateById(task);
                List<Future<FetchOutcome>> futures = new ArrayList<>();
                List<QuantSecurityEntity> batchSecurities = securities.subList(from, to);
                List<Integer> batchRequestCounts = new ArrayList<>(batchSecurities.size());
                for (QuantSecurityEntity security : batchSecurities) {
                    int requestCount = requestCounts.getOrDefault(security.getSecurityId(), count);
                    batchRequestCounts.add(requestCount);
                    futures.add(syncWorkerExecutor.submit(() -> fetchOne(task, security, requestCount)));
                }
                List<FetchOutcome> fetchedItems = new ArrayList<>();
                List<SyncOutcome> outcomes = new ArrayList<>();
                long fetchDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(fetchBatchTimeoutMillis);
                for (int futureIndex = 0; futureIndex < futures.size(); futureIndex++) {
                    Future<FetchOutcome> future = futures.get(futureIndex);
                    QuantSecurityEntity security = batchSecurities.get(futureIndex);
                    FetchOutcome fetchOutcome;
                    try {
                        fetchOutcome = future.get(remainingBatchMillis(fetchDeadline), TimeUnit.MILLISECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        interrupted = true;
                        break;
                    } catch (TimeoutException ex) {
                        future.cancel(true);
                        QuantKlineSyncDetailEntity detail = newDetail(task, security, batchRequestCounts.get(futureIndex));
                        outcomes.add(SyncOutcome.failed(security, detail,
                                new IllegalStateException("日K远端抓取超过批次等待上限")));
                        continue;
                    } catch (ExecutionException ex) {
                        outcomes.add(SyncOutcome.failed(security,
                                newDetail(task, security, batchRequestCounts.get(futureIndex)), ex.getCause()));
                        continue;
                    }
                    if (fetchOutcome.success) fetchedItems.add(fetchOutcome);
                    else outcomes.add(SyncOutcome.failed(fetchOutcome.security, fetchOutcome.detail, fetchOutcome.error));
                }
                if (!interrupted && !fetchedItems.isEmpty()) {
                    try {
                        Map<Long, KlineSyncResultDTO> resultMap = quantMarketService.persistDailyKlineBatch(
                                fetchedItems.stream().map(FetchOutcome::getFetched).collect(Collectors.toList()), false);
                        for (FetchOutcome fetched : fetchedItems) {
                            KlineSyncResultDTO result = resultMap.get(fetched.security.getSecurityId());
                            if (result == null) {
                                outcomes.add(SyncOutcome.failed(fetched.security, fetched.detail,
                                        new IllegalStateException("批量写库未返回该标的结果")));
                                continue;
                            }
                            fetched.detail.setReturnCount(result.getReturnCount());
                            fetched.detail.setWriteCount(result.getWriteCount());
                            fetched.detail.setSyncResult("SUCCESS");
                            outcomes.add(SyncOutcome.success(fetched.security, fetched.detail));
                        }
                    } catch (Exception exception) {
                        for (FetchOutcome fetched : fetchedItems) {
                            fetched.detail.setSyncResult("FAILED");
                            fetched.detail.setErrorMessage(truncate(exception.getMessage(), 1000));
                            outcomes.add(SyncOutcome.failed(fetched.security, fetched.detail, exception));
                        }
                    }
                }
                for (SyncOutcome outcome : outcomes) {
                    if (outcome.success) {
                        task.setSuccessCount(value(task.getSuccessCount()) + 1);
                    } else {
                        task.setFailedCount(value(task.getFailedCount()) + 1);
                        log.warn("同步{}日K失败: {}", outcome.security == null ? "未知标的" : outcome.security.getSymbol(),
                                outcome.errorMessage);
                    }
                    if (outcome.detail != null) {
                        outcome.detail.setFinishTime(LocalDateTime.now());
                        saveDetailSafely(outcome.detail);
                        if (!outcome.success && retryOnly && deferredRetries.size() < AUTO_RETRY_LIMIT
                                && outcome.security != null && outcome.detail.getDetailId() != null) {
                            deferredRetries.add(new DeferredRetry(outcome.security, outcome.detail));
                        }
                    }
                    task.setCompletedCount(value(task.getCompletedCount()) + 1);
                }
                if (!interrupted) {
                    task.setCurrentSecurity(null);
                    taskDao.updateById(task);
                }
                if (stopRequested) interrupted = true;
            }
            if (!interrupted && retryOnly && !deferredRetries.isEmpty()) {
                task.setCurrentSecurity(null);
                task.setMessage("首轮失败" + value(task.getFailedCount()) + "只，等待数据源熔断恢复后自动复试"
                        + deferredRetries.size() + "只");
                taskDao.updateById(task);
                if (!sleep(autoRetryCooldownMillis)) {
                    interrupted = true;
                } else {
                    RetryPassResult retryResult = retryDeferredFailures(task, deferredRetries);
                    autoRetryRecovered = retryResult.recovered;
                    interrupted = retryResult.interrupted;
                }
            }
            if (interrupted || value(task.getCompletedCount()) < value(task.getTotalCount())) {
                task.setTaskStatus(stopRequested ? "PAUSED" : "FAILED");
                task.setMessage(stopRequested
                        ? "用户请求暂停同步；已完成数据保留，后续可继续增量或重试"
                        : "同步任务被中断；已完成明细保留，重试功能会继续处理失败/中断和质量不完整标的");
            } else {
                task.setTaskStatus(value(task.getFailedCount()) > 0 ? "PARTIAL_SUCCESS" : "SUCCESS");
            }
        } catch (RuntimeException ex) {
            task.setTaskStatus("FAILED");
            task.setMessage("同步任务异常终止：" + truncate(ex.getMessage(), 800));
            log.error("日K同步任务异常终止", ex);
        } finally {
            task.setFinishTime(LocalDateTime.now());
            task.setCurrentSecurity(null);
            if (!"FAILED".equals(task.getTaskStatus())) {
                task.setMessage(taskLabel(task.getTaskType()) + "完成：成功" + value(task.getSuccessCount()) + "只，失败"
                        + value(task.getFailedCount()) + "只，跳过已完整" + value(task.getSkippedCount()) + "只"
                        + (autoRetryRecovered > 0 ? "；自动复试恢复" + autoRetryRecovered + "只" : ""));
            }
            try {
                taskDao.updateById(task);
                boolean qualityRecheckTask = retryOnly
                        || value(task.getTargetCount()) >= QuantKlineSyncConstants.FULL_HISTORY_COUNT;
                if (!interrupted && qualityRecheckTask
                        && value(task.getCompletedCount()) >= value(task.getTotalCount())
                        && !"FAILED".equals(task.getTaskStatus())
                        && quantDataQualityService.startAsync()) {
                    task.setMessage(task.getMessage() + "；已自动排队日K质量复检");
                    taskDao.updateById(task);
                }
            } catch (RuntimeException ex) {
                log.error("保存日K同步任务最终状态失败，服务重启后会按中断任务恢复", ex);
            } finally {
                synchronized (this) {
                    running = false;
                    stopRequested = false;
                }
            }
        }
        return task.getMessage();
    }

    /**
     * Preparation errors used to escape before the main try/finally block,
     * leaving an async task permanently marked RUNNING with total=0.
     */
    private void markPreparationFailure(QuantKlineSyncTaskEntity task, RuntimeException exception) {
        task.setTaskStatus("FAILED");
        task.setFinishTime(LocalDateTime.now());
        task.setCurrentSecurity(null);
        task.setMessage("同步任务准备失败：" + truncate(exception.getMessage(), 800));
        try {
            taskDao.updateById(task);
        } catch (RuntimeException updateException) {
            log.error("保存日K同步任务准备失败状态失败，taskId={}", task.getTaskId(), updateException);
        }
        log.error("日K同步任务准备阶段失败，taskId={}", task.getTaskId(), exception);
    }

    /** Performs only the remote request on a worker thread; the caller persists the whole batch. */
    private FetchOutcome fetchOne(QuantKlineSyncTaskEntity task, QuantSecurityEntity security, int count) {
        QuantKlineSyncDetailEntity detail = newDetail(task, security, count);
        try {
            KlineQueryForm form = new KlineQueryForm();
            form.setSecurityId(security.getSecurityId());
            form.setCount(count);
            form.setAdjustType("forward");
            KlineFetchResultDTO fetched = quantMarketService.fetchDailyKlinesForTask(security, form, true);
            return FetchOutcome.success(security, detail, fetched);
        } catch (Exception exception) {
            detail.setSyncResult("FAILED");
            detail.setErrorMessage(truncate(exception.getMessage(), 1000));
            return FetchOutcome.failed(security, detail, exception);
        }
    }

    private void saveDetailSafely(QuantKlineSyncDetailEntity detail) {
        try {
            if (detail.getDetailId() == null) detailDao.insert(detail);
            else detailDao.updateById(detail);
        } catch (RuntimeException exception) {
            log.warn("保存日K同步明细失败，继续处理后续标的：{}", exception.getMessage());
        }
    }

    private RetryPassResult retryDeferredFailures(QuantKlineSyncTaskEntity task,
                                                   List<DeferredRetry> deferredRetries) {
        int recovered = 0;
        for (int from = 0; from < deferredRetries.size(); from += RETRY_SYNC_BATCH_SIZE) {
            int to = Math.min(deferredRetries.size(), from + RETRY_SYNC_BATCH_SIZE);
            List<DeferredRetry> retryBatch = deferredRetries.subList(from, to);
            DeferredRetry first = retryBatch.get(0);
            task.setCurrentSecurity(first.security.getSecurityName() + " " + first.security.getSymbol());
            task.setMessage("正在批量自动复试首轮失败标的：" + (from + 1) + "-" + to + "/" + deferredRetries.size()
                    + "，已恢复" + recovered + "只");
            taskDao.updateById(task);

            List<Future<FetchOutcome>> futures = new ArrayList<>();
            for (DeferredRetry retry : retryBatch) {
                retry.detail.setSyncResult("RUNNING");
                retry.detail.setErrorMessage("首轮失败，正在批量自动复试");
                retry.detail.setFinishTime(null);
                saveDetailSafely(retry.detail);
                futures.add(syncWorkerExecutor.submit(() -> refetchOne(retry)));
            }

            List<FetchOutcome> fetchedItems = new ArrayList<>();
            List<SyncOutcome> outcomes = new ArrayList<>();
            long fetchDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(fetchBatchTimeoutMillis);
            for (int futureIndex = 0; futureIndex < futures.size(); futureIndex++) {
                Future<FetchOutcome> future = futures.get(futureIndex);
                DeferredRetry retry = retryBatch.get(futureIndex);
                try {
                    FetchOutcome fetched = future.get(remainingBatchMillis(fetchDeadline), TimeUnit.MILLISECONDS);
                    if (fetched.success) fetchedItems.add(fetched);
                    else outcomes.add(SyncOutcome.failed(fetched.security, fetched.detail, fetched.error));
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return new RetryPassResult(recovered, true);
                } catch (TimeoutException exception) {
                    future.cancel(true);
                    outcomes.add(SyncOutcome.failed(retry.security, retry.detail,
                            new IllegalStateException("日K自动复试超过批次等待上限")));
                } catch (ExecutionException exception) {
                    outcomes.add(SyncOutcome.failed(retry.security, retry.detail, exception.getCause()));
                }
            }

            if (!fetchedItems.isEmpty()) {
                try {
                    Map<Long, KlineSyncResultDTO> resultMap = quantMarketService.persistDailyKlineBatch(
                            fetchedItems.stream().map(FetchOutcome::getFetched).collect(Collectors.toList()), false);
                    for (FetchOutcome fetched : fetchedItems) {
                        KlineSyncResultDTO result = resultMap.get(fetched.security.getSecurityId());
                        if (result == null) {
                            outcomes.add(SyncOutcome.failed(fetched.security, fetched.detail,
                                    new IllegalStateException("批量写库未返回该标的结果")));
                            continue;
                        }
                        fetched.detail.setReturnCount(result.getReturnCount());
                        fetched.detail.setWriteCount(result.getWriteCount());
                        fetched.detail.setSyncResult("SUCCESS");
                        fetched.detail.setErrorMessage(null);
                        outcomes.add(SyncOutcome.success(fetched.security, fetched.detail));
                    }
                } catch (Exception exception) {
                    for (FetchOutcome fetched : fetchedItems) {
                        outcomes.add(SyncOutcome.failed(fetched.security, fetched.detail, exception));
                    }
                }
            }

            for (SyncOutcome outcome : outcomes) {
                if (outcome.detail == null) {
                    log.warn("批量自动复试出现未知标的异常: {}", outcome.errorMessage);
                    continue;
                }
                if (outcome.success) {
                    task.setFailedCount(Math.max(0, value(task.getFailedCount()) - 1));
                    task.setSuccessCount(value(task.getSuccessCount()) + 1);
                    recovered++;
                } else {
                    outcome.detail.setSyncResult("FAILED");
                    outcome.detail.setErrorMessage(truncate("自动复试仍失败：" + outcome.errorMessage, 1000));
                    log.warn("自动复试{}日K仍失败: {}", outcome.security.getSymbol(), outcome.errorMessage);
                }
                outcome.detail.setFinishTime(LocalDateTime.now());
                saveDetailSafely(outcome.detail);
            }
            task.setMessage("批量自动复试进度：" + to + "/" + deferredRetries.size()
                    + "，已恢复" + recovered + "只");
            taskDao.updateById(task);
        }
        return new RetryPassResult(recovered, false);
    }

    private FetchOutcome refetchOne(DeferredRetry retry) {
        try {
            KlineQueryForm form = new KlineQueryForm();
            form.setSecurityId(retry.security.getSecurityId());
            form.setCount(retry.detail.getRequestCount());
            form.setAdjustType("forward");
            KlineFetchResultDTO fetched = quantMarketService.fetchDailyKlinesForTask(
                    retry.security, form, true);
            return FetchOutcome.success(retry.security, retry.detail, fetched);
        } catch (Exception exception) {
            return FetchOutcome.failed(retry.security, retry.detail, exception);
        }
    }

    private boolean sleep(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private long remainingBatchMillis(long deadlineNanos) {
        return Math.max(1L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
    }

    private TaskSelection selectTaskSecurities(List<QuantSecurityEntity> all, int count, boolean retryOnly) {
        boolean qualityOnly = retryOnly || count >= QuantKlineSyncConstants.FULL_HISTORY_COUNT;
        if (!qualityOnly) {
            return new TaskSelection(all, Collections.emptyMap());
        }
        if (!retryOnly) {
            Set<Long> candidateIds = new LinkedHashSet<>(quantDataQualityDao.selectIncompleteSecurityIds());
            return selectCandidates(all, candidateIds, Collections.emptyMap());
        }

        List<QuantDataQualityEntity> qualities = quantDataQualityDao.selectListedQualities();
        Map<Long, QuantDataQualityEntity> qualityBySecurity = qualities.stream()
                .collect(Collectors.toMap(QuantDataQualityEntity::getSecurityId, item -> item, (left, right) -> right));
        Set<Long> candidateIds = qualities.stream()
                .filter(item -> retryableQualityStatus(item.getQualityStatus()))
                .map(QuantDataQualityEntity::getSecurityId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        for (Long securityId : detailDao.selectRecentFailedOrRunningSecurityIds(RECENT_FAILED_RETRY_LIMIT)) {
            QuantDataQualityEntity quality = qualityBySecurity.get(securityId);
            if (quality == null || retryableQualityStatus(quality.getQualityStatus())) {
                candidateIds.add(securityId);
            }
        }

        Map<Long, Integer> requestCounts = new HashMap<>();
        for (Long securityId : candidateIds) {
            requestCounts.put(securityId, retryRequestCount(qualityBySecurity.get(securityId)));
        }
        return selectCandidates(all, candidateIds, requestCounts);
    }

    private TaskSelection selectCandidates(List<QuantSecurityEntity> all, Set<Long> candidateIds,
                                           Map<Long, Integer> requestCounts) {
        if (candidateIds.isEmpty()) {
            return new TaskSelection(Collections.emptyList(), Collections.emptyMap());
        }
        List<QuantSecurityEntity> selected = all.stream()
                .filter(item -> candidateIds.contains(item.getSecurityId()))
                .collect(Collectors.toList());
        return new TaskSelection(selected, requestCounts);
    }

    static boolean retryableQualityStatus(String status) {
        return !QuantDataQualityStatus.COMPLETE.equals(status)
                && !QuantDataQualityStatus.INSUFFICIENT_HISTORY.equals(status)
                && !QuantDataQualityStatus.NO_TRADING_CALENDAR.equals(status);
    }

    static int retryRequestCount(QuantDataQualityEntity quality) {
        if (quality != null && QuantDataQualityStatus.MISSING_LATEST.equals(quality.getQualityStatus())) {
            int missing = quality.getMissingCount() == null ? 0 : quality.getMissingCount();
            return Math.min(60, Math.max(QuantKlineSyncConstants.INCREMENTAL_COUNT, missing + 3));
        }
        return QuantKlineSyncConstants.FULL_HISTORY_COUNT;
    }

    private void markRunningDetailsInterrupted(Long taskId) {
        List<QuantKlineSyncDetailEntity> runningDetails = detailDao.selectList(new LambdaQueryWrapper<QuantKlineSyncDetailEntity>()
                .eq(QuantKlineSyncDetailEntity::getTaskId, taskId)
                .eq(QuantKlineSyncDetailEntity::getSyncResult, "RUNNING"));
        for (QuantKlineSyncDetailEntity detail : runningDetails) {
            detail.setSyncResult("FAILED");
            detail.setFinishTime(LocalDateTime.now());
            detail.setErrorMessage("服务重启，同步明细中断；可使用重试功能继续处理");
            detailDao.updateById(detail);
        }
    }

    private Long createTask(String type, int targetCount) {
        QuantKlineSyncTaskEntity task = new QuantKlineSyncTaskEntity();
        task.setTaskType(type);
        task.setTargetCount(targetCount);
        task.setTaskStatus("RUNNING");
        task.setTotalCount(0);
        task.setCompletedCount(0);
        task.setSuccessCount(0);
        task.setFailedCount(0);
        task.setSkippedCount(0);
        task.setMessage("任务准备中");
        task.setStartTime(LocalDateTime.now());
        taskDao.insert(task);
        return task.getTaskId();
    }

    private QuantKlineSyncDetailEntity newDetail(QuantKlineSyncTaskEntity task, QuantSecurityEntity security,
                                                 int requestCount) {
        QuantKlineSyncDetailEntity detail = new QuantKlineSyncDetailEntity();
        detail.setTaskId(task.getTaskId());
        detail.setSecurityId(security.getSecurityId());
        detail.setSymbol(security.getSymbol());
        detail.setRequestCount(requestCount);
        detail.setReturnCount(0);
        detail.setWriteCount(0);
        detail.setSyncResult("RUNNING");
        detail.setStartTime(LocalDateTime.now());
        return detail;
    }

    private QuantKlineSyncTaskEntity latestTask() {
        List<QuantKlineSyncTaskEntity> list = taskDao.selectList(new LambdaQueryWrapper<QuantKlineSyncTaskEntity>()
                .orderByDesc(QuantKlineSyncTaskEntity::getTaskId).last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    private long estimateRemaining(QuantKlineSyncTaskEntity task) {
        int completed = value(task.getCompletedCount());
        int pending = Math.max(0, value(task.getTotalCount()) - completed);
        if (completed == 0 || pending == 0 || task.getStartTime() == null) return 0L;
        long elapsed = Math.max(1, Duration.between(task.getStartTime(), LocalDateTime.now()).getSeconds());
        return elapsed * pending / completed;
    }

    private String taskLabel(String type) {
        if ("FULL".equals(type)) return "完整日K同步";
        if ("RETRY_INCOMPLETE".equals(type)) return "失败/不完整标的重试";
        return "增量日K同步";
    }

    private int parseCount(String param) {
        try {
            return Math.max(1, Math.min(60, Integer.parseInt(param)));
        } catch (Exception ignored) {
            return QuantKlineSyncConstants.INCREMENTAL_COUNT;
        }
    }

    private int value(Integer number) {
        return number == null ? 0 : number;
    }

    private String truncate(String value, int length) {
        if (value == null) return "未知错误";
        return value.length() <= length ? value : value.substring(0, length);
    }

    private static class DeferredRetry {
        private final QuantSecurityEntity security;
        private final QuantKlineSyncDetailEntity detail;

        private DeferredRetry(QuantSecurityEntity security, QuantKlineSyncDetailEntity detail) {
            this.security = security;
            this.detail = detail;
        }
    }

    private static class TaskSelection {
        private final List<QuantSecurityEntity> securities;
        private final Map<Long, Integer> requestCounts;

        private TaskSelection(List<QuantSecurityEntity> securities, Map<Long, Integer> requestCounts) {
            this.securities = securities;
            this.requestCounts = requestCounts;
        }
    }

    private static class FetchOutcome {
        private final QuantSecurityEntity security;
        private final QuantKlineSyncDetailEntity detail;
        private final KlineFetchResultDTO fetched;
        private final boolean success;
        private final Throwable error;

        private FetchOutcome(QuantSecurityEntity security, QuantKlineSyncDetailEntity detail,
                             KlineFetchResultDTO fetched, boolean success, Throwable error) {
            this.security = security;
            this.detail = detail;
            this.fetched = fetched;
            this.success = success;
            this.error = error;
        }

        private KlineFetchResultDTO getFetched() {
            return fetched;
        }

        private static FetchOutcome success(QuantSecurityEntity security,
                                            QuantKlineSyncDetailEntity detail, KlineFetchResultDTO fetched) {
            return new FetchOutcome(security, detail, fetched, true, null);
        }

        private static FetchOutcome failed(QuantSecurityEntity security,
                                           QuantKlineSyncDetailEntity detail, Throwable error) {
            return new FetchOutcome(security, detail, null, false, error);
        }
    }

    private static class SyncOutcome {
        private final QuantSecurityEntity security;
        private final QuantKlineSyncDetailEntity detail;
        private final boolean success;
        private final String errorMessage;

        private SyncOutcome(QuantSecurityEntity security, QuantKlineSyncDetailEntity detail,
                            boolean success, String errorMessage) {
            this.security = security;
            this.detail = detail;
            this.success = success;
            this.errorMessage = errorMessage;
        }

        private static SyncOutcome success(QuantSecurityEntity security,
                                           QuantKlineSyncDetailEntity detail) {
            return new SyncOutcome(security, detail, true, null);
        }

        private static SyncOutcome failed(QuantSecurityEntity security,
                                          QuantKlineSyncDetailEntity detail, Throwable exception) {
            return new SyncOutcome(security, detail, false,
                    exception == null ? "未知错误" : exception.getMessage());
        }

        private static SyncOutcome failed(QuantSecurityEntity security, Throwable exception) {
            return failed(security, null, exception);
        }
    }

    private static class RetryPassResult {
        private final int recovered;
        private final boolean interrupted;

        private RetryPassResult(int recovered, boolean interrupted) {
            this.recovered = recovered;
            this.interrupted = interrupted;
        }
    }

    @PreDestroy
    public void shutdown() {
        stopRequested = true;
        executor.shutdownNow();
        syncWorkerExecutor.shutdownNow();
    }
}
