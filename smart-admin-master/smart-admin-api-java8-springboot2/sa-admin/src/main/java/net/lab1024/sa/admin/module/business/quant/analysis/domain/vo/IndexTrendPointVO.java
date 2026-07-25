package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class IndexTrendPointVO {

    private String time;
    private BigDecimal openPrice;
    private BigDecimal closePrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private BigDecimal averagePrice;
    private BigDecimal volume;
    private BigDecimal amount;
}
