package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 因子评分快照。
 *
 * <p>记录用户主动生成个股决策时的因子、配置、数据截止日和风控结果，便于后续复盘“当时为什么这么打分”。</p>
 */
@Data
@TableName("t_quant_factor_score_snapshot")
public class QuantFactorScoreSnapshotEntity {

    @TableId(type = IdType.AUTO)
    private Long snapshotId;

    private Long employeeId;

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