package net.lab1024.sa.admin.module.business.quant.market.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.QuantSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncDetailDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncDetailEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineBatchSyncStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.base.module.support.job.core.SmartJob;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

@Slf4j
@Service
public class QuantDailyKlineSyncJob implements SmartJob {

    private static final int RECENT_FAILED_RETRY_LIMIT = 5000;

    @Resource private QuantSecurityDao quantSecurityDao;
    @Resource private QuantMarketService quantMarketService;
    @Resource private QuantDataQualityDao quantDataQualityDao;
    @Resource private QuantKlineSyncTaskDao taskDao;
    @Resource private QuantKlineSyncDetailDao detailDao;
    @Resource private QuantSecurityDataClient quantSecurityDataClient;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean running;
    private volatile Long currentTaskId;

    @PostConstruct
    public void recoverInterruptedTasks() {
        List<QuantKlineSyncTaskEntity> interrupted = taskDao.selectList(new LambdaQueryWrapper<QuantKlineSyncTaskEntity>()
                .eq(QuantKlineSyncTaskEntity::getTaskStatus, "RUNNING"));
        for (QuantKlineSyncTaskEntity task : interrupted) {
            markRunningDetailsInterrupted(task.getTaskId());
            task.setTaskStatus("FAILED");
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
        int safeCount = Math.max(1, Math.min(10000, count));
        String type = retryOnly ? "RETRY_INCOMPLETE"
                : safeCount >= QuantKlineSyncConstants.FULL_HISTORY_COUNT ? "FULL" : "INCREMENTAL";
        currentTaskId = createTask(type, safeCount);
        Long taskId = currentTaskId;
        executor.submit(() -> execute(taskId, retryOnly));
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
        return detailDao.selectList(new LambdaQueryWrapper<QuantKlineSyncDetailEntity>()
                .eq(QuantKlineSyncDetailEntity::getTaskId, taskId)
                .orderByAsc(QuantKlineSyncDetailEntity::getDetailId));
    }

    private String execute(Long taskId, boolean retryOnly) {
        QuantKlineSyncTaskEntity task = taskDao.selectById(taskId);
        int count = task.getTargetCount();
        List<QuantSecurityEntity> all = quantSecurityDao.selectList(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .eq(QuantSecurityEntity::getListedFlag, true)
                .in(QuantSecurityEntity::getSecurityType, "STOCK", "ETF", "INDEX")
                .orderByAsc(QuantSecurityEntity::getSecurityId));
        List<QuantSecurityEntity> securities = selectTaskSecurities(all, count, retryOnly);
        task.setTotalCount(securities.size());
        task.setSkippedCount(all.size() - securities.size());
        task.setMessage(taskLabel(task.getTaskType()) + "进行中（AKShare优先，目标每只" + count + "根）");
        taskDao.updateById(task);

        boolean interrupted = false;
        try {
            for (QuantSecurityEntity security : securities) {
                task.setCurrentSecurity(security.getSecurityName() + " " + security.getSymbol());
                taskDao.updateById(task);
                QuantKlineSyncDetailEntity detail = newDetail(task, security);
                detailDao.insert(detail);
                String dataSource = null;
                try {
                    KlineQueryForm form = new KlineQueryForm();
                    form.setSecurityId(security.getSecurityId());
                    form.setCount(count);
                    form.setAdjustType("forward");
                    KlineSyncResultDTO result = quantMarketService.syncDailyKlinesForTask(form);
                    detail.setReturnCount(result.getReturnCount());
                    detail.setWriteCount(result.getWriteCount());
                    detail.setSyncResult("SUCCESS");
                    dataSource = result.getDataSource();
                    task.setSuccessCount(value(task.getSuccessCount()) + 1);
                } catch (Exception ex) {
                    detail.setSyncResult("FAILED");
                    detail.setErrorMessage(truncate(ex.getMessage(), 1000));
                    task.setFailedCount(value(task.getFailedCount()) + 1);
                    log.warn("同步{}日K失败: {}", security.getSymbol(), ex.getMessage());
                }
                detail.setFinishTime(LocalDateTime.now());
                detailDao.updateById(detail);
                task.setCompletedCount(value(task.getCompletedCount()) + 1);
                taskDao.updateById(task);
                if (task.getCompletedCount() < task.getTotalCount()) {
                    try {
                        Thread.sleep(quantSecurityDataClient.recommendedIntervalMillis(dataSource));
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        interrupted = true;
                        break;
                    }
                }
            }
            if (interrupted || value(task.getCompletedCount()) < value(task.getTotalCount())) {
                task.setTaskStatus("FAILED");
                task.setMessage("同步任务被中断；已完成明细保留，重试功能会继续处理失败/中断和质量不完整标的");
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
                        + value(task.getFailedCount()) + "只，跳过已完整" + value(task.getSkippedCount()) + "只");
            }
            try {
                taskDao.updateById(task);
            } catch (RuntimeException ex) {
                log.error("保存日K同步任务最终状态失败，服务重启后会按中断任务恢复", ex);
            } finally {
                synchronized (this) {
                    running = false;
                }
            }
        }
        return task.getMessage();
    }

    private List<QuantSecurityEntity> selectTaskSecurities(List<QuantSecurityEntity> all, int count, boolean retryOnly) {
        boolean qualityOnly = retryOnly || count >= QuantKlineSyncConstants.FULL_HISTORY_COUNT;
        if (!qualityOnly) {
            return all;
        }
        Set<Long> candidateIds = new LinkedHashSet<>(quantDataQualityDao.selectIncompleteSecurityIds());
        if (retryOnly) {
            candidateIds.addAll(detailDao.selectRecentFailedOrRunningSecurityIds(RECENT_FAILED_RETRY_LIMIT));
        }
        if (candidateIds.isEmpty()) {
            return Collections.emptyList();
        }
        return all.stream()
                .filter(item -> candidateIds.contains(item.getSecurityId()))
                .collect(Collectors.toList());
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

    private QuantKlineSyncDetailEntity newDetail(QuantKlineSyncTaskEntity task, QuantSecurityEntity security) {
        QuantKlineSyncDetailEntity detail = new QuantKlineSyncDetailEntity();
        detail.setTaskId(task.getTaskId());
        detail.setSecurityId(security.getSecurityId());
        detail.setSymbol(security.getSymbol());
        detail.setRequestCount(task.getTargetCount());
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

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}