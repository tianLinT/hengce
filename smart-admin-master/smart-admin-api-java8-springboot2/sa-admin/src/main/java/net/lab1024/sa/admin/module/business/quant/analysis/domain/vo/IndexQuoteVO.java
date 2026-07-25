package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class IndexQuoteVO {

    private String code;
    private String name;
    private BigDecimal lastPrice;
    private BigDecimal changePct;
    private BigDecimal changeAmount;
    private BigDecimal openPrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private BigDecimal prevClose;
    private BigDecimal amplitude;
    private BigDecimal volume;
    private BigDecimal amount;
    private LocalDateTime quoteTime;
}
