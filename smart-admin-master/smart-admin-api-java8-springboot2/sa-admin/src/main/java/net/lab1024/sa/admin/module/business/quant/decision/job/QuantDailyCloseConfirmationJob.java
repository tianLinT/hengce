package net.lab1024.sa.admin.module.business.quant.decision.job;

import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantTaskRunRecorder;
import net.lab1024.sa.admin.module.business.quant.strategy.service.QuantStrategyCloseSignalService;
import net.lab1024.sa.base.module.support.job.core.SmartJob;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 收盘确认编排任务：只有完整日K确认后，才生成正式候选并回填历史前向结果。
 * 任务本身不启用策略、不调权，也不连接券商。
 */
@Service
public class QuantDailyCloseConfirmationJob implements SmartJob {

    private static final int MAX_ATTEMPTS = 2;
    private static final String CLOSE_CONFIRMATION_TASK = "CLOSE_CONFIRMATION";
    private static final String FORWARD_FILL_TASK = "CANDIDATE_FORWARD_FILL";
    private final AtomicBoolean running = new AtomicBoolean(false);

    @Resource
    private QuantDataQualityService dataQualityService;
    @Resource
    private QuantCandidateDailySnapshotJob candidateSnapshotJob;
    @Resource
    private QuantCandidateOutcomeFillJob outcomeFillJob;
    @Resource
    private QuantStrategyCloseSignalService closeSignalService;
    @Resource
    private QuantTaskRunRecorder taskRunRecorder;

    @Override
    public String run(String param) {
        if (!running.compareAndSet(false, true)) return "收盘确认任务正在执行，本次重复触发已跳过";
        Long closeRecordId = taskRunRecorder.begin(CLOSE_CONFIRMATION_TASK, "收盘确认编排开始");
        try {
            LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
            LocalDate completed = dataQualityService.latestCompletedTradingDate();
            if (completed == null || !today.equals(completed)) {
                String message = "收盘确认暂停：今日完整日K尚未就绪，保留上一正式候选；最近完整行情日"
                        + (completed == null ? "--" : completed);
                taskRunRecorder.finish(closeRecordId, "PAUSED", 0, 0, 0, message);
                return message;
            }
            PhaseResult snapshot = runWithRetry("候选快照", () -> candidateSnapshotJob.run(param));
            if (!snapshot.success) {
                String message = "收盘确认未生成候选：" + snapshot.message;
                taskRunRecorder.finish(closeRecordId, "FAILED", 3, 0, 1, message);
                return message;
            }
            PhaseResult closeSignals = runWithRetry("收盘策略信号", () -> closeSignalService.generate(completed).getMessage());
            Long forwardRecordId = taskRunRecorder.begin(FORWARD_FILL_TASK, "正式候选前向结果回填开始");
            PhaseResult fill = runWithRetry("前向结果回填", () -> outcomeFillJob.run(param));
            recordForwardFill(forwardRecordId, fill);
            if (!fill.success) {
                String message = "收盘候选已确认；" + phaseMessage(closeSignals)
                        + "；前向结果回填失败：" + fill.message + "；下次任务将继续回填待处理记录";
                int successCount = closeSignals.success ? 2 : 1;
                taskRunRecorder.finish(closeRecordId, "PARTIAL_SUCCESS", 3, successCount,
                        3 - successCount, message);
                return message;
            }
            String message = "收盘确认完成：" + snapshot.message + "；" + phaseMessage(closeSignals)
                    + "；前向结果回填：" + fill.message;
            boolean partialSuccess = !closeSignals.success || countInMessage(fill.message, "失败") > 0;
            int successCount = partialSuccess ? 2 : 3;
            taskRunRecorder.finish(closeRecordId, partialSuccess ? "PARTIAL_SUCCESS" : "SUCCESS",
                    3, successCount, 3 - successCount, message);
            return message;
        } catch (RuntimeException exception) {
            taskRunRecorder.finish(closeRecordId, "FAILED", 3, 0, 1,
                    "收盘确认异常：" + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()));
            throw exception;
        } finally {
            running.set(false);
        }
    }

    private void recordForwardFill(Long recordId, PhaseResult fill) {
        int scannedCount = countInMessage(fill.message, "扫描");
        int updatedCount = countInMessage(fill.message, "更新");
        int failedCount = countInMessage(fill.message, "失败");
        String status;
        if (!fill.success) {
            status = fill.message != null && fill.message.contains("暂停") ? "PAUSED" : "FAILED";
            failedCount = Math.max(1, failedCount);
        } else {
            status = failedCount > 0 ? "PARTIAL_SUCCESS" : "SUCCESS";
        }
        taskRunRecorder.finish(recordId, status, scannedCount, updatedCount, failedCount, fill.message);
    }

    private int countInMessage(String message, String label) {
        if (message == null) return 0;
        Matcher matcher = Pattern.compile(Pattern.quote(label) + "(\\d+)条").matcher(message);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private PhaseResult runWithRetry(String phase, Supplier<String> action) {
        String lastMessage = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                lastMessage = action.get();
                if (successfulMessage(lastMessage)) {
                    return new PhaseResult(true, lastMessage + (attempt > 1 ? "（第" + attempt + "次尝试成功）" : ""));
                }
            } catch (RuntimeException exception) {
                lastMessage = exception.getMessage();
            }
        }
        return new PhaseResult(false, phase + "连续" + MAX_ATTEMPTS + "次未成功："
                + (lastMessage == null ? "无返回结果" : lastMessage));
    }

    private boolean successfulMessage(String message) {
        if (message == null || message.contains("暂停")) return false;
        // 前向回填按记录独立容错；即使部分标签失败，也必须保留已更新结果并让收盘编排结束。
        if (message.contains("真实结果回填：扫描")) return true;
        return !message.contains("失败") || message.contains("失败0条");
    }

    private String phaseMessage(PhaseResult result) {
        return result.success ? result.message : "收盘策略信号失败：" + result.message;
    }

    private static class PhaseResult {
        private final boolean success;
        private final String message;

        private PhaseResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }
}
