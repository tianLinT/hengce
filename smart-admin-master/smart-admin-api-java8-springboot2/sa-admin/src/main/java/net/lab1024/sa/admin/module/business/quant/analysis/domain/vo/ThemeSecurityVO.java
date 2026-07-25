package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class ThemeSecurityVO {
    private String code;
    private String symbol;
    private String securityName;
    private String market;
    private String sectorNames;
    private LocalDate quoteDate;
    private BigDecimal lastPrice;
    private BigDecimal changePct;
    private BigDecimal openPrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private BigDecimal prevClose;
    private BigDecimal amount;
    private BigDecimal turnoverRate;
    private BigDecimal peRatio;
}
