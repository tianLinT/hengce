package net.lab1024.sa.admin.module.business.quant.signal.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class SignalVO {
    private Long signalId;
    private Long strategyId;
    private String strategyName;
    private Long securityId;
    private String symbol;
    private String securityName;
    private LocalDate tradeDate;
    private String signalStage;
    private String signalType;
    private BigDecimal triggerPrice;
    private BigDecimal ma26;
    private BigDecimal ma60;
    private String signalMessage;
    private Long sourceTimestamp;
    private LocalDateTime createTime;
}
