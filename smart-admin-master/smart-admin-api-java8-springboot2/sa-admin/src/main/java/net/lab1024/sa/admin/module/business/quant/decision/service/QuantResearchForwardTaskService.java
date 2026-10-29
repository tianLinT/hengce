package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardTaskStatusVO;
import net.lab1024.sa.admin.module.business.quant.decision.job.QuantLongTaskLimits;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Serial task for the research-only frozen forward checkpoint. */
@Slf4j
@Service
public class QuantResearchForwardTaskService {

    @Resource
    private QuantFactorLayerValidationService validationService;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean running;
    private volatile String status = "IDLE";
    private volatile String message = "尚未执行冻结研究前向检查";
    private volatile Long ownerEmployeeId;
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;
    private volatile ResearchChampionForwardResultVO result;
    private volatile boolean shuttingDown;

    public synchronized boolean startAsync(Long employeeId) {
        if (running) return false;
        running = true;
        status = "RUNNING";
        message = "冻结研究冠军前向检查正在后台运行";
        ownerEmployeeId = employeeId;
        startTime = LocalDateTime.now();
        finishTime = null;
        result = null;
        executor.submit(() -> execute(employeeId));
        return true;
    }

    public ResearchChampionForwardTaskStatusVO getStatus(Long employeeId) {
        ResearchChampionForwardTaskStatusVO value = new ResearchChampionForwardTaskStatusVO();
        if (ownerEmployeeId != null && !ownerEmployeeId.equals(employeeId)) {
            value.setStatus("IDLE");
            value.setMessage(running ? "其他用户正在执行冻结研究前向检查" : "尚未执行冻结研究前向检查");
            return value;
        }
        boolean timedOut = QuantLongTaskLimits.isBackgroundTaskTimedOut(running, startTime, LocalDateTime.now());
        value.setRunning(running);
        value.setStatus(timedOut ? "TIMEOUT" : status);
        value.setMessage(timedOut
                ? "冻结研究冠军前向检查已运行超过" + QuantLongTaskLimits.BACKGROUND_TASK_TIMEOUT_MINUTES
                + "分钟，任务仍在执行，请检查数据库和计算日志"
                : message);
        value.setStartTime(startTime);
        value.setFinishTime(finishTime);
        value.setResult(result);
        return value;
    }

    private void execute(Long employeeId) {
        try {
            ResponseDTO<ResearchChampionForwardResultVO> response = validationService.runResearchForward(employeeId);
            if (response != null && Boolean.TRUE.equals(response.getOk()) && response.getData() != null) {
                result = response.getData();
                status = "SUCCESS";
                message = "冻结研究冠军前向检查完成";
            } else {
                status = "FAILED";
                message = response == null ? "冻结研究前向检查没有返回结果"
                        : StringUtils.defaultIfBlank(response.getMsg(), "冻结研究前向检查失败");
            }
        } catch (Exception exception) {
            if (!shuttingDown) {
                status = "FAILED";
                message = StringUtils.abbreviate(StringUtils.defaultIfBlank(
                        exception.getMessage(), exception.getClass().getSimpleName()), 500);
                log.error("冻结研究冠军前向检查失败，employeeId={}", employeeId, exception);
            }
        } finally {
            finishTime = LocalDateTime.now();
            if (shuttingDown) {
                status = "PAUSED";
                message = "服务关闭，冻结研究前向检查已中断；重启后请人工重新运行";
            }
            running = false;
        }
    }

    @PreDestroy
    public synchronized void shutdown() {
        shuttingDown = true;
        executor.shutdownNow();
        if (running) {
            status = "PAUSED";
            message = "服务关闭，冻结研究前向检查已中断；重启后请人工重新运行";
            finishTime = LocalDateTime.now();
            running = false;
        }
    }
}
