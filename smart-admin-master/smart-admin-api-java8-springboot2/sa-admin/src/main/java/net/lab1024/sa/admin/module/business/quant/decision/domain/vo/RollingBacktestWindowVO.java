package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class RollingBacktestWindowVO {
    private Integer sequenceNo;
    private LocalDate trainingStartDate;
    private LocalDate trainingEndDate;
    private LocalDate validationStartDate;
    private LocalDate validationEndDate;
    private BigDecimal trainingReturnPct;
    private BigDecimal validationReturnPct;
    private BigDecimal benchmarkReturnPct;
    private BigDecimal excessReturnPct;
    private BigDecimal maxDrawdownPct;
    private BigDecimal sharpeRatio;
    private Integer tradeCount;
    private String marketRegime;
    private String marketRegimeLabel;
    private Boolean qualified;
    private List<String> qualificationNotes = new ArrayList<>();
}
