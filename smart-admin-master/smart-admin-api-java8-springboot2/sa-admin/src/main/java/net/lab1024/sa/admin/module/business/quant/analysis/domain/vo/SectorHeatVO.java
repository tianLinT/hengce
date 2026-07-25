package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class SectorHeatVO {
    private String sectorCode;
    private String sectorName;
    private String sectorType;
    private LocalDate quoteDate;
    private BigDecimal latestPoint;
    private BigDecimal changePct;
    private BigDecimal changeAmount;
    private BigDecimal amount;
    private BigDecimal mainNetInflow;
    private Integer riseCount;
    private Integer fallCount;
    private Integer flatCount;
}
