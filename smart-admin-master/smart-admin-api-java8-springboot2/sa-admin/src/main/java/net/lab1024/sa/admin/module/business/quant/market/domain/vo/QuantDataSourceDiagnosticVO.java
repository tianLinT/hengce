package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 数据源 7/30 天趋势诊断、失败原因和慢操作汇总。 */
@Data
public class QuantDataSourceDiagnosticVO {

    private LocalDateTime generatedTime;
    private List<QuantDataSourceHealthTrendVO> trend7Days = new ArrayList<>();
    private List<QuantDataSourceHealthTrendVO> trend30Days = new ArrayList<>();
    private List<FailureReason> failureReasonTop = new ArrayList<>();
    private List<SlowOperation> slowOperationTop = new ArrayList<>();

    @Data
    public static class FailureReason {
        private String category;
        private String categoryLabel;
        private String reasonSample;
        private Long failureCount = 0L;
        private String sourceCodes;
        private LocalDateTime latestTime;
    }

    @Data
    public static class SlowOperation {
        private String sourceCode;
        private String sourceName;
        private String operation;
        private Long requestCount = 0L;
        private Long failureCount = 0L;
        private Long timeoutCount = 0L;
        private Long avgLatencyMillis;
        private Long maxLatencyMillis;
        private LocalDateTime latestTime;
    }
}