package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class PortfolioBacktestResultVO {
    private Long runId;
    private LocalDate startDate;
    private LocalDate endDate;
    /** 回测运行实际可见的最后行情日期。 */
    private LocalDate dataCutoffDate;
    private String poolDescription;
    private Integer securityCount;
    private Long strategyVersionId;
    private String strategyVersionName;
    /** 与正式候选、横截面和滚动验证可直接比较的统一配置指纹。 */
    private String factorConfigFingerprint;
    private BigDecimal initialCapital;
    private BigDecimal finalEquity;
    private BigDecimal finalCash;
    private BigDecimal totalReturnPct;
    private BigDecimal annualizedReturnPct;
    private BigDecimal maxDrawdownPct;
    private BigDecimal sharpeRatio;
    private BigDecimal sortinoRatio;
    private BigDecimal calmarRatio;
    private BigDecimal turnoverRatePct;
    private BigDecimal totalFee;
    private BigDecimal feeRatioPct;
    private BigDecimal profitFactor;
    private Integer tradeCount;
    private Integer failedOrderCount;
    private Integer partialOrderCount;
    private Integer cancelledOrderCount;
    private Integer maxObservedPositionCount;
    private String benchmarkCode;
    private String benchmarkName;
    private String benchmarkStatus;
    private String benchmarkNote;
    private BigDecimal benchmarkReturnPct;
    private BigDecimal excessReturnPct;
    private String industryConcentrationStatus;
    private List<PortfolioBacktestPointVO> equityCurve = new ArrayList<>();
    private String executionAuditNote;
    private String adjustType;
    private Integer corporateActionCount;
    private BigDecimal corporateActionCashAmount;
    private BigDecimal corporateActionShareDelta;
    private String corporateActionNote;
    private List<OrderReasonStatVO> failedOrderStats = new ArrayList<>();
    private List<OrderReasonStatVO> partialOrderStats = new ArrayList<>();
    private List<PortfolioBacktestOrderVO> orders = new ArrayList<>();
    private List<PortfolioBacktestHoldingVO> holdings = new ArrayList<>();
}
