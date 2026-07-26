package net.lab1024.sa.admin.module.business.quant.validation.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveTradeEntity;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class LiveTradeComparisonVO extends QuantLiveTradeEntity {
    private String matchStatus;
    private LocalDate paperTradeDate;
    private BigDecimal paperQuantity;
    private BigDecimal paperPrice;
    private BigDecimal paperAmount;
    private BigDecimal paperFee;
    private BigDecimal executionDeviationPct;
    private BigDecimal quantityCompletionPct;
    private BigDecimal actualFeeRatePct;
    private BigDecimal paperFeeRatePct;
    private BigDecimal feeRateDeviationPct;
    private Long tradeDateDeviationDays;
}
