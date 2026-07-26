package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class ZhituRealtimeQuoteVO {
    private LocalDateTime quoteTime;
    private BigDecimal lastPrice;
    private BigDecimal changePct;
    private BigDecimal changeAmount;
    private BigDecimal volume;
    private BigDecimal amount;
    private BigDecimal amplitudePct;
    private BigDecimal turnoverRate;
    private BigDecimal peRatio;
    private BigDecimal pbRatio;
    private BigDecimal volumeRatio;
    private BigDecimal openPrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private BigDecimal prevClose;
    private BigDecimal totalMarketValue;
    private BigDecimal floatMarketValue;
    private BigDecimal change60Pct;
    private BigDecimal changeYearPct;
}
