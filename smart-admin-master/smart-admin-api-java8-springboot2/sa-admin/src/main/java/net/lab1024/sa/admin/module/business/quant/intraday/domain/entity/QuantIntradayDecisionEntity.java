package net.lab1024.sa.admin.module.business.quant.intraday.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 可审计的盘中操作建议快照，不代表真实订单。 */
@Data
@TableName("t_quant_intraday_decision")
public class QuantIntradayDecisionEntity {
    @TableId(type = IdType.AUTO)
    private Long decisionId;
    private Long employeeId;
    private Long securityId;
    private Long configId;
    private String traceId;
    private String decisionSource;
    private Long replayRunId;
    private LocalDateTime decisionTime;
    private LocalDateTime signalTime;
    private LocalDateTime orderTime;
    private LocalDateTime fillTime;
    private LocalDateTime quoteTime;
    private String marketStatus;
    private String rawAction;
    private String action;
    private String actionLabel;
    private Integer intradayScore;
    private String dailyAction;
    private Integer dailyScore;
    private BigDecimal currentPrice;
    private BigDecimal entryLow;
    private BigDecimal entryHigh;
    private BigDecimal stopLoss;
    private BigDecimal targetPrice;
    private BigDecimal recommendedTradeQuantity;
    private BigDecimal recommendedTradeAmount;
    private BigDecimal availableQuantity;
    private LocalDateTime validUntil;
    private Boolean staleFlag;
    private Boolean shadowModeFlag;
    private String tradability;
    private Boolean executableFlag;
    private String blockReason;
    private String triggerSource;
    private String previousAction;
    private String transitionReason;
    private String priceBasis;
    private Long adjustFactorSnapshotId;
    private Integer clockSkewSeconds;
    private String reasonJson;
    private String riskJson;
    private LocalDateTime createTime;
}

