package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthVO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 统一记录外部量化数据源的最近健康状态。 */
@Service
public class QuantDataSourceHealthService {

    private final Map<String, HealthState> states = new ConcurrentHashMap<>();

    public void recordSuccess(String sourceCode, String sourceName, String baseUrl,
                              String operation, long latencyMillis, String note) {
        HealthState state = state(sourceCode, sourceName);
        synchronized (state) {
            LocalDateTime now = LocalDateTime.now();
            state.sourceName = StringUtils.defaultIfBlank(sourceName, state.sourceName);
            state.baseUrl = baseUrl;
            state.enabled = true;
            state.status = "UP";
            state.lastOperation = operation;
            state.lastCheckTime = now;
            state.lastSuccessTime = now;
            state.lastLatencyMillis = Math.max(0L, latencyMillis);
            state.consecutiveFailures = 0;
            state.successCount++;
            state.lastError = null;
            state.note = note;
        }
    }

    public void recordFailure(String sourceCode, String sourceName, String baseUrl,
                              String operation, long latencyMillis, String error) {
        HealthState state = state(sourceCode, sourceName);
        synchronized (state) {
            LocalDateTime now = LocalDateTime.now();
            state.sourceName = StringUtils.defaultIfBlank(sourceName, state.sourceName);
            state.baseUrl = baseUrl;
            state.enabled = true;
            state.status = "DOWN";
            state.lastOperation = operation;
            state.lastCheckTime = now;
            state.lastFailureTime = now;
            state.lastLatencyMillis = Math.max(0L, latencyMillis);
            state.consecutiveFailures++;
            state.failureCount++;
            state.lastError = StringUtils.abbreviate(StringUtils.defaultIfBlank(error, "未知错误"), 500);
            state.note = "最近一次请求失败，盘中行情和同步任务可能降级或停止";
        }
    }

    public void recordDisabled(String sourceCode, String sourceName, String baseUrl, String note) {
        HealthState state = state(sourceCode, sourceName);
        synchronized (state) {
            state.sourceName = StringUtils.defaultIfBlank(sourceName, state.sourceName);
            state.baseUrl = baseUrl;
            state.enabled = false;
            state.status = "DISABLED";
            state.lastOperation = "CONFIG";
            state.lastCheckTime = LocalDateTime.now();
            state.note = StringUtils.defaultIfBlank(note, "数据源未启用");
        }
    }

    public QuantDataSourceHealthVO snapshot(String sourceCode) {
        HealthState state = states.get(sourceCode);
        return state == null ? null : copy(state);
    }

    public List<QuantDataSourceHealthVO> list() {
        List<QuantDataSourceHealthVO> result = new ArrayList<>();
        for (HealthState state : states.values()) {
            result.add(copy(state));
        }
        result.sort(Comparator.comparing(QuantDataSourceHealthVO::getSourceCode));
        return result;
    }

    private HealthState state(String sourceCode, String sourceName) {
        return states.computeIfAbsent(sourceCode, key -> new HealthState(key, sourceName));
    }

    private QuantDataSourceHealthVO copy(HealthState state) {
        synchronized (state) {
            QuantDataSourceHealthVO vo = new QuantDataSourceHealthVO();
            vo.setSourceCode(state.sourceCode);
            vo.setSourceName(state.sourceName);
            vo.setStatus(state.status);
            vo.setEnabled(state.enabled);
            vo.setBaseUrl(state.baseUrl);
            vo.setLastOperation(state.lastOperation);
            vo.setLastCheckTime(state.lastCheckTime);
            vo.setLastSuccessTime(state.lastSuccessTime);
            vo.setLastFailureTime(state.lastFailureTime);
            vo.setLastLatencyMillis(state.lastLatencyMillis);
            vo.setConsecutiveFailures(state.consecutiveFailures);
            vo.setSuccessCount(state.successCount);
            vo.setFailureCount(state.failureCount);
            vo.setLastError(state.lastError);
            vo.setNote(state.note);
            return vo;
        }
    }

    private static class HealthState {
        private final String sourceCode;
        private String sourceName;
        private String status = "UNKNOWN";
        private Boolean enabled = true;
        private String baseUrl;
        private String lastOperation;
        private LocalDateTime lastCheckTime;
        private LocalDateTime lastSuccessTime;
        private LocalDateTime lastFailureTime;
        private Long lastLatencyMillis;
        private Integer consecutiveFailures = 0;
        private Long successCount = 0L;
        private Long failureCount = 0L;
        private String lastError;
        private String note = "尚未发起数据源请求";

        private HealthState(String sourceCode, String sourceName) {
            this.sourceCode = sourceCode;
            this.sourceName = sourceName;
        }
    }
}
