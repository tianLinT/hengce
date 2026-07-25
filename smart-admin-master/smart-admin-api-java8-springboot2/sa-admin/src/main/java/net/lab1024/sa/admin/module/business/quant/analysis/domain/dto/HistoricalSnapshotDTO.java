package net.lab1024.sa.admin.module.business.quant.analysis.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class HistoricalSnapshotDTO {
    private LocalDate tradeDate;
    private BigDecimal openPrice;
    private BigDecimal closePrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private BigDecimal amount;
    private BigDecimal changePct;
    private BigDecimal changeAmount;
    private BigDecimal turnoverRate;
}
