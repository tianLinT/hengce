package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationTaskStatusVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 串行执行耗时的横截面因子验证，避免 HTTP 网关超时中断计算。 */
@Slf4j
@Service
public class QuantFactorLayerValidationTaskService {

    @Resource
    private QuantFactorLayerValidationService validationService;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean running;
    private volatile String status = "IDLE";
    private volatile String message = "尚未执行横截面因子验证";
    private volatile Long ownerEmployeeId;
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;
    private volatile FactorLayerValidationResultVO result;

    public synchronized boolean startAsync(FactorLayerValidationForm form, Long employeeId) {
        if (running) return false;
        running = true;
        status = "RUNNING";
        message = "横截面因子验证正在后台运行";
        ownerEmployeeId = employeeId;
        startTime = LocalDateTime.now();
        finishTime = null;
        result = null;
        executor.submit(() -> execute(form, employeeId));
        return true;
    }

    public FactorLayerValidationTaskStatusVO getStatus(Long employeeId) {
        if (ownerEmployeeId != null && !ownerEmployeeId.equals(employeeId)) {
            FactorLayerValidationTaskStatusVO idle = new FactorLayerValidationTaskStatusVO();
            idle.setStatus("IDLE");
            idle.setMessage(running ? "其他用户正在执行横截面因子验证" : "尚未执行横截面因子验证");
            return idle;
        }
        FactorLayerValidationTaskStatusVO taskStatus = new FactorLayerValidationTaskStatusVO();
        taskStatus.setRunning(running);
        taskStatus.setStatus(status);
        taskStatus.setMessage(message);
        taskStatus.setStartTime(startTime);
        taskStatus.setFinishTime(finishTime);
        taskStatus.setResult(result);
        return taskStatus;
    }

    private void execute(FactorLayerValidationForm form, Long employeeId) {
        try {
            ResponseDTO<FactorLayerValidationResultVO> response = validationService.validate(form, employeeId);
            if (response != null && Boolean.TRUE.equals(response.getOk()) && response.getData() != null) {
                result = response.getData();
                status = "SUCCESS";
                message = "横截面因子验证完成，批次记录已更新";
            } else {
                status = "FAILED";
                message = response == null ? "横截面因子验证没有返回结果"
                        : StringUtils.defaultIfBlank(response.getMsg(), "横截面因子验证失败");
            }
        } catch (Exception exception) {
            status = "FAILED";
            message = safeMessage(exception);
            log.error("横截面因子验证后台任务失败，employeeId={}", employeeId, exception);
        } finally {
            finishTime = LocalDateTime.now();
            running = false;
        }
    }

    private String safeMessage(Exception exception) {
        return StringUtils.abbreviate(
                StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 500);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}