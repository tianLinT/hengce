package net.lab1024.sa.admin.module.business.quant.monitor.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantAlertEventEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorAuditEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorPolicyEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorReportEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantStrategyLifecycleEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceDiagnosticVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthVO;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class QuantMonitorOverviewVO {
    private QuantRiskGateResult riskGate;
    private QuantMonitorPolicyEntity policy;
    private DataHealth dataHealth = new DataHealth();
    private TaskHealth taskHealth = new TaskHealth();
    private AccountHealth accountHealth = new AccountHealth();
    private DriftMetrics drift20 = new DriftMetrics();
    private DriftMetrics drift60 = new DriftMetrics();
    private String industryConcentrationStatus = "不可计算：当前标的资料没有可靠行业字段，系统不会伪造行业集中度";
    private List<QuantStrategyLifecycleEntity> strategies = new ArrayList<>();
    private List<QuantAlertEventEntity> alerts = new ArrayList<>();
    private List<QuantMonitorReportEntity> reports = new ArrayList<>();
    private List<QuantMonitorAuditEntity> audits = new ArrayList<>();
    private List<QuantDataSourceHealthVO> dataSources = new ArrayList<>();
    private QuantDataSourceDiagnosticVO dataSourceDiagnostics = new QuantDataSourceDiagnosticVO();
    private OpsHealth opsHealth = new OpsHealth();
    private SyncDashboard syncDashboard = new SyncDashboard();
    private SqlUpgradeLedger sqlUpgradeLedger = new SqlUpgradeLedger();

    @Data
    public static class DataHealth {
        private LocalDate expectedTradeDate;
        private LocalDate latestQuoteDate;
        private Integer staleTradingDays = 0;
        private Integer qualityTotalCount = 0;
        private Integer completeCount = 0;
        private BigDecimal completeRatioPct = BigDecimal.ZERO;
        private List<DataHealthType> typeHealth = new ArrayList<>();
        private List<DataHealthTrend> trend7Days = new ArrayList<>();
    }

    @Data
    public static class DataHealthType {
        private String securityType;
        private String securityTypeLabel;
        private Integer totalCount = 0;
        private Integer checkedCount = 0;
        private Integer completeCount = 0;
        private Integer missingLatestCount = 0;
        private Integer middleGapCount = 0;
        private Integer insufficientHistoryCount = 0;
        private Integer anomalyCount = 0;
        private Integer uncheckedCount = 0;
        private BigDecimal completeRatioPct = BigDecimal.ZERO;
        private LocalDate latestQuoteDate;
        private LocalDate expectedTradeDate;
        private String sampleProblemSymbols;
    }

    @Data
    public static class DataHealthTrend {
        private LocalDate snapshotDate;
        private String securityType;
        private String securityTypeLabel;
        private Integer totalCount = 0;
        private Integer completeCount = 0;
        private BigDecimal completeRatioPct = BigDecimal.ZERO;
        private Integer missingLatestCount = 0;
        private Integer anomalyCount = 0;
        private Integer uncheckedCount = 0;
        private LocalDate latestQuoteDate;
        private LocalDate expectedTradeDate;
        private String sampleProblemSymbols;
        private LocalDateTime checkTime;
    }

    @Data
    public static class TaskHealth {
        private String latestTaskStatus;
        private String latestTaskMessage;
        private LocalDateTime latestTaskTime;
        private Integer consecutiveFailures = 0;
    }

    @Data
    public static class AccountHealth {
        private Boolean accountPresent = false;
        private Long accountId;
        private String accountName;
        private String accountStatus;
        private BigDecimal totalEquity = BigDecimal.ZERO;
        private BigDecimal dailyReturnPct = BigDecimal.ZERO;
        private BigDecimal maxDrawdownPct = BigDecimal.ZERO;
        private Integer consecutiveLosses = 0;
        private BigDecimal totalPositionPct = BigDecimal.ZERO;
    }

    @Data
    public static class DriftMetrics {
        private Integer windowTradingDays;
        private LocalDate startDate;
        private LocalDate endDate;
        private Integer orderCount = 0;
        private Integer filledOrderCount = 0;
        private BigDecimal fillRatePct = BigDecimal.ZERO;
        private Integer completedSellCount = 0;
        private BigDecimal sellWinRatePct = BigDecimal.ZERO;
        private BigDecimal profitLossRatio;
        private BigDecimal returnPct = BigDecimal.ZERO;
        private BigDecimal maxDrawdownPct = BigDecimal.ZERO;
    }
    @Data
    public static class OpsHealth {
        private LocalDateTime checkedTime;
        private String overallStatus = "UNKNOWN";
        private List<ServiceHealth> services = new ArrayList<>();
        private RuntimeHealth runtime = new RuntimeHealth();
        private SyncSummary latestSync = new SyncSummary();
        private CandidateObservationHealth candidateObservation = new CandidateObservationHealth();
        private ResearchForwardHealth researchForward = new ResearchForwardHealth();
        private List<String> suggestions = new ArrayList<>();
    }

    @Data
    public static class ResearchForwardHealth {
        /** CURRENT / STALE / NOT_STARTED / STORAGE_UNAVAILABLE。 */
        private String status = "STORAGE_UNAVAILABLE";
        private Long forwardRunId;
        private Long employeeId;
        private Long baselineValidationRunId;
        private LocalDate baselineEndDate;
        private LocalDate observationEndDate;
        private LocalDate latestTradeDate;
        private Integer lagTradingDays = 0;
        private Integer availableDateCount = 0;
        private String checkpointStatus;
        private LocalDateTime updateTime;
        private String message;
    }

    @Data
    public static class CandidateObservationHealth {
        /** READY / WAITING_SNAPSHOT / JOB_RUNNING / JOB_TIMEOUT / JOB_FAILED / SNAPSHOT_STALE / CANDIDATE_COUNT_ABNORMAL / OUTCOME_BACKLOG / JOB_DISABLED / JOB_MISSING / STORAGE_UNAVAILABLE。 */
        private String status = "STORAGE_UNAVAILABLE";
        private Boolean jobRegistered = false;
        private Boolean jobEnabled = false;
        private String triggerValue;
        private LocalDateTime lastExecuteTime;
        private Boolean lastRunSuccess;
        private LocalDateTime lastRunTime;
        private String lastRunResult;
        private Boolean jobRunning = false;
        private Boolean runTimedOut = false;
        private Long runningDurationMinutes = 0L;
        private Integer consecutiveFailureCount = 0;
        private LocalDate latestSnapshotDate;
        private LocalDate latestTradeDate;
        private Integer snapshotLagTradingDays = 0;
        private Integer snapshotDayCount = 0;
        private Integer stockSnapshotCount = 0;
        private Integer etfSnapshotCount = 0;
        private Integer latestStockSnapshotCount = 0;
        private Integer latestEtfSnapshotCount = 0;
        private Integer matured10Count = 0;
        private Integer pending5Count = 0;
        private Integer pending10Count = 0;
        private Integer pending20Count = 0;
        private Boolean observationStarted = false;
        private String message;
    }

    @Data
    public static class ServiceHealth {
        private String serviceCode;
        private String serviceName;
        private String status = "UNKNOWN";
        private Long latencyMillis;
        private LocalDateTime lastCheckTime;
        private String message;
    }

    @Data
    public static class SqlUpgradeLedger {
        private Boolean storageAvailable = true;
        private String message;
        private List<SqlUpgradeRecord> records = new ArrayList<>();
    }

    @Data
    public static class SqlUpgradeRecord {
        private Long recordId;
        private String scriptName;
        private String scriptChecksum;
        private String upgradeVersion;
        private String executeStatus;
        private String operatorName;
        private String hostName;
        private LocalDateTime startTime;
        private LocalDateTime finishTime;
        private Long durationMillis;
        private String message;
    }

    @Data
    public static class RuntimeHealth {
        private Integer availableProcessors;
        private Long maxMemoryMb;
        private Long totalMemoryMb;
        private Long freeMemoryMb;
        private Long usedMemoryMb;
        private BigDecimal usedMemoryPct = BigDecimal.ZERO;
        private BigDecimal systemCpuLoadPct;
        private BigDecimal processCpuLoadPct;
        private Long systemTotalMemoryMb;
        private Long systemFreeMemoryMb;
        private Long systemUsedMemoryMb;
        private BigDecimal systemUsedMemoryPct = BigDecimal.ZERO;
        private String systemMetricSource;
    }

    @Data
    public static class SyncSummary {
        private Long syncRecordId;
        private String syncType;
        private String syncStatus;
        private Integer requestCount = 0;
        private Integer successCount = 0;
        private Integer failCount = 0;
        private String message;
        private LocalDateTime startTime;
        private LocalDateTime finishTime;
        private Long durationMillis;
    }

    @Data
    public static class SyncDashboard {
        private Integer totalCount = 0;
        private Integer runningCount = 0;
        private Integer waitingCount = 0;
        private Integer pausedCount = 0;
        private Integer timeoutCount = 0;
        private Integer successCount = 0;
        private Integer failedCount = 0;
        private Integer partialCount = 0;
        private Integer unknownCount = 0;
        private Integer totalRequestCount = 0;
        private Integer totalSuccessCount = 0;
        private Integer totalFailCount = 0;
        private Long avgDurationMillis;
        private Long maxDurationMillis;
        private LocalDateTime latestStartTime;
        private LocalDateTime latestFinishTime;
        private String latestStatus;
        private String latestMessage;
        private List<SyncTaskItem> recentTasks = new ArrayList<>();
        private List<SyncTaskItem> failedTasks = new ArrayList<>();
    }

    @Data
    public static class SyncTaskItem {
        private Long id;
        private String sourceTable;
        private String taskType;
        /** 各任务表原始状态，便于排查状态映射。 */
        private String rawStatus;
        /** WAITING/RUNNING/SUCCESS/PARTIAL_SUCCESS/PAUSED/FAILED/TIMEOUT/UNKNOWN。 */
        private String status;
        private Integer requestCount = 0;
        private Integer totalCount = 0;
        private Integer completedCount = 0;
        private Integer successCount = 0;
        private Integer failCount = 0;
        private Integer skippedCount = 0;
        private String currentSecurity;
        private String message;
        private LocalDateTime startTime;
        private LocalDateTime finishTime;
        /** 任务最近一次进度更新时间；运行超时优先按此时间判断。 */
        private LocalDateTime heartbeatTime;
        private Long durationMillis;
    }
}
