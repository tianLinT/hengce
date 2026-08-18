package net.lab1024.sa.admin.module.business.quant.monitor.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantAlertEventEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorAuditEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorPolicyEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorReportEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantStrategyLifecycleEntity;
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

    @Data
    public static class DataHealth {
        private LocalDate expectedTradeDate;
        private LocalDate latestQuoteDate;
        private Integer staleTradingDays = 0;
        private Integer qualityTotalCount = 0;
        private Integer completeCount = 0;
        private BigDecimal completeRatioPct = BigDecimal.ZERO;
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
}
