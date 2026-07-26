package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@TableName("t_quant_rolling_backtest_window")
public class QuantRollingBacktestWindowEntity {
    @TableId(type = IdType.AUTO) private Long windowId;
    private Long runId;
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
    private String qualificationNotesJson;
}
