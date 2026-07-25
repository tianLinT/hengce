package net.lab1024.sa.admin.module.business.quant.analysis.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class FundFlowOverviewVO {
    private LocalDateTime dataTime;
    private String sectorType;
    private String dataSource;
    private String dataNote;
    private BigDecimal industryMainNetInflow;
    private Integer inflowSectorCount;
    private Integer outflowSectorCount;
    private List<SectorFundFlowVO> inflowSectors = new ArrayList<>();
    private List<SectorFundFlowVO> outflowSectors = new ArrayList<>();
}
