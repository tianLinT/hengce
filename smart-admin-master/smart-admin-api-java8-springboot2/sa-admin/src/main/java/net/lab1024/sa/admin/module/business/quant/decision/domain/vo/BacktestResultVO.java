package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class BacktestResultVO {
    private Long securityId;
    private String symbol;
    private String securityName;
    private LocalDate startDate;
    private LocalDate endDate;
    private BigDecimal initialCapital;
    private BigDecimal finalEquity;
    private BigDecimal totalReturnPct;
    private BigDecimal annualizedReturnPct;
    private BigDecimal benchmarkReturnPct;
    private BigDecimal maxDrawdownPct;
    private BigDecimal winRatePct;
    private BigDecimal payoffRatio;
    private BigDecimal profitFactor;
    private BigDecimal sharpeRatio;
    private BigDecimal calmarRatio;
    private BigDecimal averageHoldingDays;
    private BigDecimal totalFee;
    private Integer consecutiveLossCount;
    private Integer failedOrderCount;
    private Integer tradeCount;
    private Integer tradingDays;
    private String strategyDescription;
    private List<BacktestTradeVO> trades = new ArrayList<>();
    private List<BacktestOrderVO> orders = new ArrayList<>();
    private List<BacktestPointVO> equityCurve = new ArrayList<>();
}
