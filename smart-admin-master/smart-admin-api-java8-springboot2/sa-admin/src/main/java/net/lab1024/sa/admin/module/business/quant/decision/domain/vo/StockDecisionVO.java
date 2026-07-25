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
    private Boolean dataSufficient;
    private String dataNote;
    private List<FactorScoreVO> factors = new ArrayList<>();
    private List<String> reasons = new ArrayList<>();
    private List<String> risks = new ArrayList<>();
}
