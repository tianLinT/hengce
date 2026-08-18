package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class QuantFactorScoreSnapshotVO {
    private Long snapshotId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private LocalDate scoreDate;
    private LocalDate dataCutoffDate;
    private LocalDateTime analyzedTime;
    private Long strategyVersionId;
    private String strategyVersionName;
    private Integer totalScore;
    private String action;
    private BigDecimal currentPrice;
    private LocalDate financialReportDate;
    private LocalDate financialDisclosureDate;
    private String adjustType;
    private String snapshotSource;
    private String factorJson;

    private String percentileJson;
    private String metricsJson;
    private String configJson;
    private String riskGateJson;
    private LocalDateTime createTime;
}