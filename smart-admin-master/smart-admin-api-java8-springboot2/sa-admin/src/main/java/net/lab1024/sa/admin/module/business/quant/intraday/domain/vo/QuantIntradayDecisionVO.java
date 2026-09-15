package net.lab1024.sa.admin.module.business.quant.intraday.domain.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** PC和移动端共用的盘中操作建议，不代表真实订单。 */
@Data
public class QuantIntradayDecisionVO {
    private Long decisionId;
    private String traceId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private Long configId;
    private Integer configVersion;
    private String configName;
    private Boolean shadowMode;
    private LocalDateTime decisionTime;
    private LocalDateTime quoteTime;
    private LocalDateTime validUntil;
    private String marketStatus;
    private boolean stale;
    private String action;
    private String rawAction;
    private String actionLabel;
    private String dailyAction;
    private String dailyActionLabel;
    private Integer dailyScore;
    private Integer intradayScore;
    private BigDecimal currentPrice;
    private BigDecimal entryLow;
    private BigDecimal entryHigh;
    private BigDecimal stopLoss;
    private BigDecimal targetPrice;
    private BigDecimal heldQuantity;
    private BigDecimal availableQuantity;
    private BigDecimal recommendedTradeQuantity;
    private BigDecimal recommendedTradeAmount;
    private BigDecimal targetPositionPct;
    private boolean tradeReferenceAllowed;
    private String tradability;
    private boolean executable;
    private String blockReason;
    private BigDecimal limitOrderRatio;
    private String triggerSource;
    private String previousAction;
    private String transitionReason;
    private String priceBasis;
    private Long adjustFactorSnapshotId;
    private String executionNote;
    private String secondaryConfirmationMode;
    private String secondaryConfirmationStatus;
    private Integer secondaryConfirmationBars;
    private LocalDateTime secondaryConfirmationTime;
    private String secondaryConfirmationNote;
    private Boolean secondaryConfirmationPassed;
    private QuantIntradayFeatureVO features;
    private List<String> reasons = new ArrayList<>();
    private List<String> risks = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();
}

