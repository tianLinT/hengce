package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class ZhituLimitPriceVO {
    private LocalDate tradeDate;
    private BigDecimal upperLimitPrice;
    private BigDecimal lowerLimitPrice;
}
