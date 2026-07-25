package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class RealtimeQuoteVO {
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private BigDecimal lastPrice;
    private BigDecimal prevClose;
    private BigDecimal openPrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private Long volume;
    private BigDecimal amount;
    @Schema(description = "小数形式，例如0.01表示1%")
    private BigDecimal changePct;
    private BigDecimal changeAmount;
    private BigDecimal amplitude;
    private BigDecimal turnoverRate;
    private String session;
    private Long sourceTimestamp;
    private LocalDateTime quoteTime;
    private BigDecimal ma26;
    private BigDecimal ma60;
    private String trendStatus;
    private Boolean delayedFlag;
}
