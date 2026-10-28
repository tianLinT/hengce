package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class StockDecisionVO {
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private LocalDate quoteDate;
    private LocalDateTime analyzedTime;
    private BigDecimal currentPrice;
    private Boolean heldFlag;
    private BigDecimal quantity;
    private BigDecimal costPrice;
    private BigDecimal holdingProfitPct;
    private BigDecimal positionPct;
    /** 风险门禁和数据质量处置前的模型原始动作。 */
    private String modelAction;
    private String action;
    private String actionLabel;
    private Integer totalScore;
    private String confidence;
    private String horizon;
    private BigDecimal entryLow;
    private BigDecimal entryHigh;
    private BigDecimal stopLoss;
    private BigDecimal targetPrice1;
    private BigDecimal targetPrice2;
    private BigDecimal recommendedPositionPct;
    private BigDecimal targetPositionPct;
    private String tradeSide;
    private BigDecimal recommendedTradeAmount;
    private BigDecimal recommendedTradeQuantity;
    private BigDecimal operationRatioPct;
    private BigDecimal estimatedRemainingQuantity;
    private BigDecimal estimatedRemainingAmount;
    private String positionPlanDescription;
    /** 当前建议是否通过统一买入门禁；卖出/减仓不受新增买入门禁阻断。 */
    private Boolean buyAllowed;
    /** 门禁状态：OPEN/BLOCKED。 */
    private String riskGateStatus;
    /** 买入被阻断时的原因。 */
    private String buyBlockReason;
    /** 参与本次判断的风控依据。 */
    private List<String> riskGateReasons = new ArrayList<>();
    /** 禁止进入新买入结果集的硬原因。 */
    private List<String> exclusionReasons = new ArrayList<>();
    /** 模型动作被调整为更保守动作的原因。 */
    private List<String> degradationReasons = new ArrayList<>();
    /** 日线推荐仅在该交易日有效，出现新收盘K线后必须重算。 */
    private LocalDate recommendationValidThrough;
    /** 本次评分保存后的快照ID，便于复盘追溯。 */
    private Long scoreSnapshotId;
    /** 快照保存状态或提示。 */
    private String factorSnapshotNote;
    /** 本次评分使用的正式日K截止日期。 */
    private LocalDate factorDataCutoffDate;
    /** 基本面因子使用的最近财报披露日期。 */
    private LocalDate financialDisclosureDate;
    /** 本次评分关联的策略版本名称。 */
    private String strategyVersionName;
    private Boolean dataSufficient;
    private String dataNote;
    private List<FactorScoreVO> factors = new ArrayList<>();
    /** 因子横向分位，第一版为同类市场分位。 */
    private List<QuantFactorPercentileVO> factorPercentiles = new ArrayList<>();
    private List<String> reasons = new ArrayList<>();
    private List<String> risks = new ArrayList<>();
}
