package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class SectorFundFlowVO {
    private Integer rank;
    private String sectorCode;
    private String sectorName;
    private String sectorType;
    private BigDecimal latestPoint;
    private BigDecimal changePct;
    private BigDecimal mainNetInflow;
    private BigDecimal mainNetInflowPct;
    private BigDecimal superLargeNetInflow;
    private BigDecimal superLargeNetInflowPct;
    private BigDecimal largeNetInflow;
    private BigDecimal largeNetInflowPct;
    private BigDecimal mediumNetInflow;
    private BigDecimal mediumNetInflowPct;
    private BigDecimal smallNetInflow;
    private BigDecimal smallNetInflowPct;
}
