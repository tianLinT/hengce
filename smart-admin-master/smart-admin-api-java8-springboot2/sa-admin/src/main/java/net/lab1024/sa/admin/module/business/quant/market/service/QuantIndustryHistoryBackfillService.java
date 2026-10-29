package net.lab1024.sa.admin.module.business.quant.market.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantIndustryBackfillStatusVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 按月末观察日串行回填BaoStock历史行业，连续失败时自动停止。 */
@Slf4j
@Service
public class QuantIndustryHistoryBackfillService {

    private static final int MAX_CONSECUTIVE_FAILURES = 3;

    @Resource
    private QuantIndustrySyncService industrySyncService;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean running;
    private volatile boolean stopRequested;
    private volatile LocalDate rangeStart;
    private volatile LocalDate rangeEnd;
    private volatile int stepMonths;
    private volatile int totalSnapshots;
    private volatile int processedSnapshots;
    private volatile int successSnapshots;
    private volatile int failedSnapshots;
    private volatile int writtenRows;
    private volatile LocalDate currentSnapshotDate;
    private volatile String lastError;
    private volatile String message = "尚未执行历史行业回填";
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;

    public synchronized boolean startAsync(LocalDate start, LocalDate end, int months) {
        List<LocalDate> dates = buildSnapshotDates(start, end, months, LocalDate.now());
        if (running) return false;
        running = true;
        stopRequested = false;
        rangeStart = start;
        rangeEnd = end;
        stepMonths = months;
        totalSnapshots = dates.size();
        processedSnapshots = 0;
        successSnapshots = 0;
        failedSnapshots = 0;
        writtenRows = 0;
        currentSnapshotDate = null;
        lastError = null;
        message = "历史行业回填任务已启动";
        startTime = LocalDateTime.now();
        finishTime = null;
        executor.submit(() -> execute(dates));
        return true;
    }

    List<LocalDate> buildSnapshotDates(LocalDate start, LocalDate end, int months, LocalDate today) {
        if (start == null || end == null || start.isAfter(end)) {
            throw new BusinessException("历史行业回填起止日期无效");
        }
        if (!end.isBefore(today)) {
            throw new BusinessException("历史行业回填截止日期必须早于今天");
        }
        if (months < 1 || months > 12) {
            throw new BusinessException("历史行业回填步长必须为1至12个月");
        }
        List<LocalDate> result = new ArrayList<>();
        result.add(start);
        YearMonth cursor = YearMonth.from(start).plusMonths(months);
        YearMonth endMonth = YearMonth.from(end);
        while (!cursor.isAfter(endMonth)) {
            LocalDate observation = cursor.atEndOfMonth();
            if (observation.isAfter(end)) observation = end;
            if (!result.get(result.size() - 1).equals(observation)) result.add(observation);
            cursor = cursor.plusMonths(months);
        }
        if (result.isEmpty() || !result.get(result.size() - 1).equals(end)) result.add(end);
        if (result.size() > 120) {
            throw new BusinessException("历史行业回填观察日超过120个，请增大月份步长或缩小日期范围");
        }
        return result;
    }

    public QuantIndustryBackfillStatusVO getStatus() {
        QuantIndustryBackfillStatusVO result = new QuantIndustryBackfillStatusVO();
        result.setRunning(running);
        result.setStopRequested(stopRequested);
        result.setRangeStart(rangeStart);
        result.setRangeEnd(rangeEnd);
        result.setStepMonths(stepMonths);
        result.setTotalSnapshots(totalSnapshots);
        result.setProcessedSnapshots(processedSnapshots);
        result.setSuccessSnapshots(successSnapshots);
        result.setFailedSnapshots(failedSnapshots);
        result.setProgressPct(totalSnapshots == 0 ? 0 : (int) Math.round(processedSnapshots * 100.0 / totalSnapshots));
        result.setWrittenRows(writtenRows);
        result.setCurrentSnapshotDate(currentSnapshotDate);
        result.setLastError(lastError);
        result.setMessage(message);
        result.setStartTime(startTime);
        result.setFinishTime(finishTime);
        return result;
    }

    public synchronized boolean stop() {
        if (!running) return false;
        stopRequested = true;
        message = "已提交停止请求，将在当前历史行业观察日完成后停止";
        return true;
    }

    private void execute(List<LocalDate> dates) {
        int consecutiveFailures = 0;
        boolean stoppedByFailures = false;
        boolean stoppedByRequest = false;
        try {
            for (LocalDate date : dates) {
                if (stopRequested) {
                    stoppedByRequest = true;
                    break;
                }
                currentSnapshotDate = date;
                message = "正在回填历史行业观察日：" + date;
                try {
                    QuantIndustrySyncService.HistoricalSyncResult result =
                            industrySyncService.syncHistoricalSnapshot(date, true);
                    successSnapshots++;
                    writtenRows += result.getWrittenCount();
                    consecutiveFailures = 0;
                    lastError = null;
                } catch (RuntimeException exception) {
                    failedSnapshots++;
                    consecutiveFailures++;
                    lastError = safeMessage(exception);
                    log.warn("历史行业观察日{}回填失败：{}", date, lastError);
                } finally {
                    processedSnapshots++;
                }
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    stoppedByFailures = true;
                    break;
                }
            }
            message = stoppedByRequest
                    ? "历史行业回填已手动停止：已完成" + processedSnapshots + "期"
                    : stoppedByFailures
                    ? "连续3个历史行业观察日失败，任务已停止：" + lastError
                    : "历史行业回填完成：成功" + successSnapshots + "期，失败" + failedSnapshots
                    + "期，写入/更新" + writtenRows + "条";
        } finally {
            currentSnapshotDate = null;
            finishTime = LocalDateTime.now();
            running = false;
            stopRequested = false;
        }
    }

    private String safeMessage(RuntimeException exception) {
        return StringUtils.abbreviate(
                StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 500);
    }

    @PreDestroy
    public void shutdown() {
        stopRequested = true;
        executor.shutdownNow();
    }
}
