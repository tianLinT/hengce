package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 形态回测滚动训练/样本外验证窗口。 */
@Data
@TableName("t_quant_pattern_backtest_window")
public class QuantPatternBacktestWindowEntity {
    @TableId(type = IdType.AUTO)
    private Long windowId;
    private Long runId;
    private Integer sequenceNo;
    private LocalDate trainingStartDate;
    private LocalDate trainingEndDate;
    private LocalDate validationStartDate;
    private LocalDate validationEndDate;
    private Integer trainingSampleCount;
    private Integer validationSampleCount;
    private BigDecimal trainingHitRatePct;
    private BigDecimal validationHitRatePct;
    private BigDecimal validationAverageReturnPct;
    private BigDecimal validationMaxDrawdownPct;
    private BigDecimal validationFalseBreakoutRatePct;
    private Boolean qualified;
    private String qualificationNotesJson;
}