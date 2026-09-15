package net.lab1024.sa.admin.module.business.quant.decision.job;

import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.strategy.service.QuantStrategyCloseSignalService;
import net.lab1024.sa.base.module.support.job.core.SmartJob;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * 收盘确认编排任务：只有完整日K确认后，才生成正式候选并回填历史前向结果。
 * 任务本身不启用策略、不调权，也不连接券商。
 */
@Service
public class QuantDailyCloseConfirmationJob implements SmartJob {

    private static final int MAX_ATTEMPTS = 2;
    private final AtomicBoolean running = new AtomicBoolean(false);

    @Resource
    private QuantDataQualityService dataQualityService;
    @Resource
    private QuantCandidateDailySnapshotJob candidateSnapshotJob;
    @Resource
    private QuantCandidateOutcomeFillJob outcomeFillJob;
    @Resource
    private QuantStrategyCloseSignalService closeSignalService;

    @Override
    public String run(String param) {
        if (!running.compareAndSet(false, true)) return "收盘确认任务正在执行，本次重复触发已跳过";
        try {
            LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
            LocalDate completed = dataQualityService.latestCompletedTradingDate();
            if (completed == null || !today.equals(completed)) {
                return "收盘确认暂停：今日完整日K尚未就绪，保留上一正式候选；最近完整行情日"
                        + (completed == null ? "--" : completed);
            }
            PhaseResult snapshot = runWithRetry("候选快照", () -> candidateSnapshotJob.run(param));
            if (!snapshot.success) return "收盘确认未生成候选：" + snapshot.message;
            PhaseResult closeSignals = runWithRetry("收盘策略信号", () -> closeSignalService.generate(completed).getMessage());
            PhaseResult fill = runWithRetry("前向结果回填", () -> outcomeFillJob.run(param));
            if (!fill.success) {
                return "收盘候选已确认；" + phaseMessage(closeSignals)
                        + "；前向结果回填失败：" + fill.message + "；下次任务将继续回填待处理记录";
            }
            return "收盘确认完成：" + snapshot.message + "；" + phaseMessage(closeSignals)
                    + "；前向结果回填：" + fill.message;
        } finally {
            running.set(false);
        }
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
