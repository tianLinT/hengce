package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_portfolio_backtest_run")
public class QuantPortfolioBacktestRunEntity {
    @TableId(type = IdType.AUTO)
    private Long runId;
    private Long employeeId;
    private Long strategyVersionId;
    private String strategyVersionName;
    private String poolType;
    private String securityType;
    private Long watchlistGroupId;
    private String poolDescription;
    private Integer securityCount;
    private String benchmarkCode;
    private String benchmarkStatus;
    private LocalDate startDate;
    private LocalDate endDate;
    private BigDecimal initialCapital;
    private BigDecimal finalEquity;
    private BigDecimal finalCash;
    private BigDecimal totalReturnPct;
    private BigDecimal annualizedReturnPct;
    private BigDecimal maxDrawdownPct;
    private BigDecimal sharpeRatio;
    private BigDecimal calmarRatio;
    private BigDecimal turnoverRatePct;
    private BigDecimal totalFee;
    private Integer tradeCount;
    private Integer failedOrderCount;
    private Integer maxObservedPositionCount;
    private BigDecimal benchmarkReturnPct;
    private BigDecimal excessReturnPct;
    private String benchmarkNote;
    private String industryConcentrationStatus;
    private String parametersJson;
    private LocalDateTime createTime;
}
