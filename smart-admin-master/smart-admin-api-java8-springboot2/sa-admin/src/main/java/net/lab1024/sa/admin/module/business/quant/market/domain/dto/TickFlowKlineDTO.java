package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class TickFlowKlineDTO {
    private LocalDate tradeDate;
    private BigDecimal openPrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private BigDecimal closePrice;
    private BigDecimal prevClose;
    private Long volume;
    private BigDecimal amount;
    private Long timestamp;
}
