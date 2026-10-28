package net.lab1024.sa.admin.module.business.quant.market.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorHeatVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityConceptDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantConceptSyncStatusVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 概念板块成分同步。每次运行保存一个按日快照，数据源或单个板块失败不会终止其余板块。
 */
@Slf4j
@Service
public class QuantSecurityConceptSyncService {

    private static final String SOURCE = "EASTMONEY";
    private static final String TYPE = "CONCEPT";
    private static final String ACTIVE_SLOT = "CONCEPT_SYNC";
    private static final int PAGE_BATCH = 200;
    private static final int STALE_TASK_MINUTES = 30;
    private static final String INTERRUPTED_MESSAGE = "服务重启或任务心跳超时，原任务已转为可继续；将从数据库检查点恢复";

    @Resource
    private EastmoneyAnalysisClient eastmoneyAnalysisClient;
    @Resource
    private QuantSecurityConceptDao conceptDao;
    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-security-concept-sync");
        thread.setDaemon(true);
        return thread;
    });
    private final List<SectorHeatVO> concepts = new ArrayList<>();
    private final Set<String> processedCodes = new LinkedHashSet<>();
    private final Set<String> failedCodes = new LinkedHashSet<>();
    private final Map<String, QuantSecurityEntity> conceptSecurities = new HashMap<>();
    private volatile QuantSecurityConceptSyncTaskEntity task;
    private volatile boolean pauseRequested;
    private volatile boolean paused;
    private volatile int cursor;

    @PostConstruct
    public synchronized void recoverInterruptedTask() {
        recoverStaleRunningTasks();
        restoreLatestTaskState();
        if (task != null && "PAUSED".equals(task.getTaskStatus())) {
            log.warn("概念同步任务#{}已恢复为可继续状态，已处理{}个、失败{}个",
                    task.getTaskId(), processedCodes.size(), failedCodes.size());
        }
    }

    public synchronized boolean startAsync() {
        if (running.get()) return false;
        recoverStaleRunningTasks();
        failedCodes.clear();
        processedCodes.clear();
        concepts.clear();
        cursor = 0;
        paused = false;
        pauseRequested = false;
        LocalDate snapshotDate = LocalDate.now();
        QuantSecurityConceptSyncTaskEntity newTask = new QuantSecurityConceptSyncTaskEntity();
        newTask.setTaskStatus("RUNNING");
        newTask.setActiveSlot(ACTIVE_SLOT);
        newTask.setSnapshotDate(snapshotDate);
        newTask.setTotalConceptCount(0);
        newTask.setProcessedConceptCount(0);
        newTask.setSuccessConceptCount(0);
        newTask.setFailedConceptCount(0);
        newTask.setConstituentCount(0);
        newTask.setProcessedConceptCodes("");
        newTask.setFailedConceptCodes("");
        newTask.setMessage("概念板块目录正在加载，任务即将开始");
        newTask.setStartTime(LocalDateTime.now());
        try {
            conceptDao.insertTask(newTask);
        } catch (DuplicateKeyException exception) {
            restoreLatestTaskState();
            return false;
        }
        task = newTask;
        running.set(true);
        executor.submit(this::bootstrapAndExecute);
        return true;
    }

    /**
     * 目录和主数据准备可能访问外部数据源，不能阻塞开始同步接口的 HTTP 请求。
     * 任务记录先落库并立即返回，准备完成后沿用同一个后台执行线程进入逐概念同步。
     */
    private void bootstrapAndExecute() {
        try {
            List<SectorHeatVO> loaded = eastmoneyAnalysisClient.getConceptSectors();
            if (loaded == null || loaded.isEmpty()) throw new BusinessException("东方财富未返回概念板块目录");
            ensureConceptSecurities(loaded);
            concepts.clear();
            concepts.addAll(loaded);
            restoreLegacyProcessedCodes(loaded);
            cursor = 0;
            if (task != null) {
                task.setTotalConceptCount(concepts.size());
                task.setMessage(processedCodes.isEmpty()
                        ? "概念板块成分同步正在后台执行"
                        : "概念板块成分同步已从数据库检查点恢复");
                persistTask();
            }
            execute();
        } catch (RuntimeException exception) {
            failBootstrap(exception, "概念板块目录加载失败，未开始抓取成分");
        }
    }

    public synchronized boolean pause() {
        if (!running.get()) return false;
        pauseRequested = true;
        updateMessage("正在完成当前概念，随后暂停");
        return true;
    }

    public synchronized boolean resumeAsync() {
        if (running.get()) return false;
        refreshRecoverableState();
        if (task == null || !"PAUSED".equals(task.getTaskStatus())) return false;
        if (!claimCurrentTask()) return false;
        pauseRequested = false;
        paused = false;
        running.set(true);
        task.setTaskStatus("RUNNING");
        task.setActiveSlot(ACTIVE_SLOT);
        task.setMessage("概念板块目录正在重新加载，将从数据库检查点继续");
        persistTask();
        executor.submit(this::bootstrapAndExecute);
        return true;
    }

    public synchronized boolean retryFailedAsync() {
        if (running.get()) return false;
        refreshRecoverableState();
        if (task == null || failedCodes.isEmpty() && value(task.getFailedConceptCount()) <= 0) return false;
        final Set<String> retryCodes = new LinkedHashSet<>(failedCodes);
        if (!claimCurrentTask()) return false;
        running.set(true);
        task.setTaskStatus("RUNNING");
        task.setActiveSlot(ACTIVE_SLOT);
        task.setTotalConceptCount(retryCodes.size());
        task.setProcessedConceptCount(0);
        task.setSuccessConceptCount(0);
        task.setFailedConceptCount(0);
        task.setConstituentCount(0);
        task.setProcessedConceptCodes("");
        task.setFailedConceptCodes("");
        task.setMessage("失败概念重试已启动");
        task.setStartTime(LocalDateTime.now());
        task.setFinishTime(null);
        processedCodes.clear();
        failedCodes.clear();
        concepts.clear();
        cursor = 0;
        paused = false;
        pauseRequested = false;
        persistTask();
        executor.submit(() -> bootstrapRetryAndExecute(retryCodes));
        return true;
    }

    public synchronized QuantConceptSyncStatusVO getStatus() {
        if (!running.get()) refreshRecoverableState();
        QuantSecurityConceptSyncTaskEntity current = task;
        QuantConceptSyncStatusVO result = new QuantConceptSyncStatusVO();
        if (current != null) {
            result.setTaskId(current.getTaskId());
            result.setTaskStatus(current.getTaskStatus());
            result.setSnapshotDate(current.getSnapshotDate());
            result.setTotalConceptCount(current.getTotalConceptCount());
            result.setProcessedConceptCount(current.getProcessedConceptCount());
            result.setSuccessConceptCount(current.getSuccessConceptCount());
            result.setFailedConceptCount(current.getFailedConceptCount());
            result.setConstituentCount(current.getConstituentCount());
            result.setCurrentConcept(current.getCurrentConcept());
            result.setLastError(current.getLastError());
            result.setMessage(current.getMessage());
            result.setStartTime(current.getStartTime());
            result.setFinishTime(current.getFinishTime());
        }
        boolean effectiveRunning = running.get() || current != null && "RUNNING".equals(current.getTaskStatus());
        boolean effectivePaused = current != null && "PAUSED".equals(current.getTaskStatus());
        result.setRunning(effectiveRunning);
        result.setPaused(effectivePaused);
        result.setCanResume(!effectiveRunning && effectivePaused);
        result.setCanRetry(!effectiveRunning && (!failedCodes.isEmpty()
                || current != null && value(current.getFailedConceptCount()) > 0));
        return result;
    }

    private void bootstrapRetryAndExecute(Set<String> retryCodes) {
        try {
            List<SectorHeatVO> loaded = eastmoneyAnalysisClient.getConceptSectors();
            if (loaded == null || loaded.isEmpty()) throw new BusinessException("东方财富未返回概念板块目录");
            ensureConceptSecurities(loaded);
            concepts.clear();
            for (SectorHeatVO concept : loaded) {
                if (concept != null && (retryCodes.isEmpty() || retryCodes.contains(concept.getSectorCode()))) {
                    concepts.add(concept);
                }
            }
            if (concepts.isEmpty()) throw new BusinessException("失败概念已不在最新概念目录中");
            task.setTotalConceptCount(concepts.size());
            task.setMessage("失败概念重试正在后台执行");
            persistTask();
            execute();
        } catch (RuntimeException exception) {
            failBootstrap(exception, "失败概念重试准备失败");
        }
    }

    private void execute() {
        try {
            Map<String, QuantSecurityEntity> securities = loadSecurities();
            while (cursor < concepts.size() && !pauseRequested) {
                SectorHeatVO concept = concepts.get(cursor);
                cursor++;
                if (concept == null || StringUtils.isBlank(concept.getSectorCode())
                        || processedCodes.contains(concept.getSectorCode())) {
                    continue;
                }
                if (task != null) {
                    task.setCurrentConcept(concept.getSectorName());
                    task.setLastError(null);
                }
                try {
                    int written = syncOne(concept, securities);
                    task.setSuccessConceptCount(value(task.getSuccessConceptCount()) + 1);
                    task.setConstituentCount(value(task.getConstituentCount()) + written);
                    failedCodes.remove(concept.getSectorCode());
                } catch (RuntimeException exception) {
                    failedCodes.add(concept.getSectorCode());
                    task.setFailedConceptCount(value(task.getFailedConceptCount()) + 1);
                    task.setLastError(StringUtils.abbreviate(StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 900));
                    log.warn("概念板块成分同步失败 {}({})：{}", concept.getSectorName(), concept.getSectorCode(), task.getLastError());
                } finally {
                    processedCodes.add(concept.getSectorCode());
                    task.setProcessedConceptCount(processedCountForCurrentDirectory());
                    // 进度写库失败不能中断成分抓取；同时降低每个概念一次 UPDATE 带来的连接压力。
                    if (value(task.getProcessedConceptCount()) % 5 == 0 || cursor >= concepts.size() || pauseRequested) {
                        persistTask();
                    }
                }
            }
            if (pauseRequested && hasPendingConcepts()) {
                paused = true;
                task.setTaskStatus("PAUSED");
                task.setActiveSlot(null);
                task.setMessage("任务已暂停，已处理" + value(task.getProcessedConceptCount()) + "/" + concepts.size() + "个概念，可继续执行");
            } else {
                conceptDao.aggregateToSecurity(SOURCE, task.getSnapshotDate());
                task.setTaskStatus(value(task.getFailedConceptCount()) > 0 ? "PARTIAL_SUCCESS" : "SUCCESS");
                task.setActiveSlot(null);
                task.setMessage("概念成分同步完成：成功" + value(task.getSuccessConceptCount()) + "，失败" + value(task.getFailedConceptCount()) + "，写入" + value(task.getConstituentCount()) + "条");
                task.setFinishTime(LocalDateTime.now());
            }
            persistTask();
        } catch (RuntimeException exception) {
            if (task != null) {
                task.setTaskStatus("FAILED");
                task.setLastError(StringUtils.abbreviate(StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 900));
                task.setMessage("概念成分同步任务失败，已保留已写入快照");
                task.setFinishTime(LocalDateTime.now());
                task.setActiveSlot(null);
                persistTask();
            }
            log.error("概念板块成分同步任务失败", exception);
        } finally {
            if (task != null) {
                task.setCurrentConcept(null);
                persistTask();
            }
            running.set(false);
        }
    }

    private int syncOne(SectorHeatVO concept, Map<String, QuantSecurityEntity> securities) {
        List<ThemeSecurityVO> rows = eastmoneyAnalysisClient.getSectorSecurities(concept.getSectorCode(), concept.getSectorName(), 5000);
        List<QuantSecurityConceptEntity> batch = new ArrayList<>();
        LocalDate snapshotDate = task.getSnapshotDate();
        LocalDateTime now = LocalDateTime.now();
        int matchedCount = 0;
        for (ThemeSecurityVO row : rows == null ? new ArrayList<ThemeSecurityVO>() : rows) {
            if (row == null || StringUtils.isBlank(row.getSymbol())) continue;
            QuantSecurityEntity security = securities.get(row.getSymbol().toUpperCase());
            if (security == null) continue;
            QuantSecurityConceptEntity entity = new QuantSecurityConceptEntity();
            entity.setSecurityId(security.getSecurityId());
            entity.setSymbol(security.getSymbol());
            entity.setConceptCode(concept.getSectorCode());
            entity.setConceptName(StringUtils.defaultIfBlank(concept.getSectorName(), concept.getSectorCode()));
            entity.setConceptType(TYPE);
            entity.setSource(SOURCE);
            entity.setSnapshotDate(snapshotDate);
            entity.setEffectiveFlag(true);
            entity.setFetchedAt(now);
            entity.setCreateTime(now);
            entity.setUpdateTime(now);
            batch.add(entity);
            matchedCount++;
            if (batch.size() >= PAGE_BATCH) {
                conceptDao.upsertBatch(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) conceptDao.upsertBatch(batch);
        // 成分快照与板块自身日K使用不同的远端接口。历史K接口偶发断流时，
        // 不能把已经成功写入的成分判成整个概念失败；后续可通过再次同步补齐K线。
        try {
            syncConceptKline(concept);
        } catch (RuntimeException exception) {
            log.warn("概念板块日K暂未同步 {}({})，不影响成分快照：{}",
                    concept.getSectorName(), concept.getSectorCode(),
                    StringUtils.abbreviate(StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 300));
        }
        return matchedCount;
    }

    /** 概念板块自身的日K独立落库，股票成分快照仍按原逻辑保存。 */
    private void syncConceptKline(SectorHeatVO concept) {
        QuantSecurityEntity security = conceptSecurities.get(concept.getSectorCode());
        if (security == null || security.getSecurityId() == null) return;
        List<TickFlowKlineDTO> rows = eastmoneyAnalysisClient.getSectorKlines(concept.getSectorCode(), 1500);
        if (rows == null || rows.isEmpty()) return;
        List<QuantDailyQuoteEntity> entities = new ArrayList<>(rows.size());
        for (TickFlowKlineDTO row : rows) {
            if (row == null || row.getTradeDate() == null || row.getClosePrice() == null) continue;
            QuantDailyQuoteEntity entity = new QuantDailyQuoteEntity();
            entity.setSecurityId(security.getSecurityId());
            entity.setTradeDate(row.getTradeDate());
            entity.setAdjustType("forward");
            entity.setOpenPrice(row.getOpenPrice());
            entity.setHighPrice(row.getHighPrice());
            entity.setLowPrice(row.getLowPrice());
            entity.setClosePrice(row.getClosePrice());
            entity.setPrevClose(row.getPrevClose());
            entity.setVolume(row.getVolume());
            entity.setAmount(row.getAmount());
            entity.setSourceTimestamp(row.getTimestamp());
            entities.add(entity);
        }
        for (int from = 0; from < entities.size(); from += 300) {
            dailyQuoteDao.upsertBatch(entities.subList(from, Math.min(from + 300, entities.size())));
        }
    }

    private void ensureConceptSecurities(List<SectorHeatVO> sectors) {
        List<QuantSecurityEntity> entities = new ArrayList<>();
        List<String> symbols = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (SectorHeatVO sector : sectors) {
            if (sector == null || StringUtils.isBlank(sector.getSectorCode())) continue;
            QuantSecurityEntity entity = new QuantSecurityEntity();
            entity.setSymbol("CONCEPT." + sector.getSectorCode());
            entity.setCode(sector.getSectorCode());
            entity.setSecurityName(StringUtils.defaultIfBlank(sector.getSectorName(), sector.getSectorCode()));
            entity.setConceptNames(entity.getSecurityName());
            entity.setCreateTime(now);
            entity.setUpdateTime(now);
            entities.add(entity);
            symbols.add(entity.getSymbol());
        }
        for (int from = 0; from < entities.size(); from += 200) {
            securityDao.upsertConceptBatch(entities.subList(from, Math.min(from + 200, entities.size())));
        }
        conceptSecurities.clear();
        for (QuantSecurityEntity entity : securityDao.selectBySymbols(symbols)) {
            conceptSecurities.put(entity.getCode(), entity);
        }
    }

    private Map<String, QuantSecurityEntity> loadSecurities() {
        Map<String, QuantSecurityEntity> result = new LinkedHashMap<>();
        List<QuantSecurityEntity> rows = securityDao.selectListedSecurities("ALL");
        for (QuantSecurityEntity row : rows) {
            if (row == null) continue;
            if (StringUtils.isNotBlank(row.getSymbol())) {
                result.put(row.getSymbol().toUpperCase(), row);
            }
            // 兼容历史主数据中 symbol 格式不一致的记录，优先按代码+市场关联。
            if (StringUtils.isNotBlank(row.getCode()) && StringUtils.isNotBlank(row.getMarket())) {
                result.putIfAbsent((row.getCode() + "." + row.getMarket()).toUpperCase(), row);
            }
        }
        return result;
    }

    private void updateMessage(String message) {
        if (task != null) {
            task.setMessage(message);
            persistTask();
        }
    }

    private synchronized void refreshRecoverableState() {
        recoverStaleRunningTasks();
        restoreLatestTaskState();
    }

    private void recoverStaleRunningTasks() {
        int recovered = conceptDao.markInterruptedTasksRecoverable(
                LocalDateTime.now().minusMinutes(STALE_TASK_MINUTES), INTERRUPTED_MESSAGE);
        if (recovered > 0) log.warn("已将{}个遗留概念同步任务转为可继续状态", recovered);
    }

    private void restoreLatestTaskState() {
        QuantSecurityConceptSyncTaskEntity latest = conceptDao.selectLatestTask();
        if (latest == null) return;
        boolean changedTask = task == null || !latest.getTaskId().equals(task.getTaskId());
        task = latest;
        processedCodes.clear();
        processedCodes.addAll(parseCodes(latest.getProcessedConceptCodes()));
        failedCodes.clear();
        failedCodes.addAll(parseCodes(latest.getFailedConceptCodes()));
        paused = "PAUSED".equals(latest.getTaskStatus());
        pauseRequested = false;
        cursor = 0;
        if (changedTask) concepts.clear();
    }

    private boolean claimCurrentTask() {
        if (task == null || task.getTaskId() == null) return false;
        try {
            return conceptDao.claimTask(task.getTaskId(), ACTIVE_SLOT) == 1;
        } catch (DuplicateKeyException exception) {
            restoreLatestTaskState();
            return false;
        }
    }

    private void restoreLegacyProcessedCodes(List<SectorHeatVO> loaded) {
        if (!processedCodes.isEmpty() || task == null || value(task.getProcessedConceptCount()) <= 0) return;
        int legacyCount = Math.min(value(task.getProcessedConceptCount()), loaded.size());
        for (int index = 0; index < legacyCount; index++) {
            SectorHeatVO concept = loaded.get(index);
            if (concept != null && StringUtils.isNotBlank(concept.getSectorCode())) {
                processedCodes.add(concept.getSectorCode());
            }
        }
        task.setProcessedConceptCount(processedCountForCurrentDirectory());
        task.setMessage("旧任务未保存逐项检查点，已按原处理数量恢复；失败项重试将保守覆盖全部概念");
        persistTask();
    }

    private int processedCountForCurrentDirectory() {
        int count = 0;
        for (SectorHeatVO concept : concepts) {
            if (concept != null && processedCodes.contains(concept.getSectorCode())) count++;
        }
        return count;
    }

    private boolean hasPendingConcepts() {
        for (SectorHeatVO concept : concepts) {
            if (concept != null && StringUtils.isNotBlank(concept.getSectorCode())
                    && !processedCodes.contains(concept.getSectorCode())) return true;
        }
        return false;
    }

    private Set<String> parseCodes(String text) {
        Set<String> result = new LinkedHashSet<>();
        for (String code : StringUtils.split(StringUtils.defaultString(text), ',')) {
            if (StringUtils.isNotBlank(code)) result.add(code.trim());
        }
        return result;
    }

    private void failBootstrap(RuntimeException exception, String message) {
        if (task != null) {
            task.setTaskStatus("FAILED");
            task.setActiveSlot(null);
            task.setLastError(StringUtils.abbreviate(
                    StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 900));
            task.setMessage(message);
            task.setFinishTime(LocalDateTime.now());
            persistTask();
        }
        log.error(message, exception);
        running.set(false);
    }

    private void persistTask() {
        if (task == null || task.getTaskId() == null) return;
        task.setProcessedConceptCodes(String.join(",", processedCodes));
        task.setFailedConceptCodes(String.join(",", failedCodes));
        try {
            conceptDao.updateTask(task);
        } catch (RuntimeException exception) {
            // 任务主流程和状态心跳解耦，避免一次 MySQL 通信超时丢弃已写入的成分数据，
            // 也确保任务结束时仍有机会执行 aggregateToSecurity 回写标的中心。
            log.warn("概念成分同步进度写库失败，继续执行：{}", StringUtils.abbreviate(
                    StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 500));
        }
    }

    private int value(Integer number) { return number == null ? 0 : number; }

    @PreDestroy
    public synchronized void destroy() {
        if (running.get() && task != null) {
            pauseRequested = true;
            paused = true;
            task.setTaskStatus("PAUSED");
            task.setActiveSlot(null);
            task.setMessage("服务正在关闭，任务已保存检查点，可在重启后继续");
            persistTask();
        }
        executor.shutdownNow();
    }
}
