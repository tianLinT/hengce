package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 形态时点回测运行及汇总指标。 */
@Data
@TableName("t_quant_pattern_backtest_run")
public class QuantPatternBacktestRunEntity {
    @TableId(type = IdType.AUTO)
    private Long runId;
    private Long employeeId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String period;
    private String adjustType;
    private String configVersion;
    private LocalDate startDate;
    private LocalDate endDate;
    private LocalDate dataCutoffDate;
    private Integer forwardBars;
    private Integer minConfidence;
    private Integer trainingBars;
    private Integer validationBars;
    private Integer stepBars;
    private Integer maxWindows;
    private Integer sampleCount;
    private Integer targetHitCount;
    private Integer invalidatedCount;
    private Integer horizonCount;
    private Integer unresolvedCount;
    private BigDecimal hitRatePct;
    private BigDecimal averageDirectionReturnPct;
    private BigDecimal payoffRatio;
    private BigDecimal maxDrawdownPct;
    private BigDecimal falseBreakoutRatePct;
    private Integer windowCount;
    private Integer qualifiedWindowCount;
    private String conclusion;
    private String conclusionLabel;
    private String description;
    private String pointInTimeNote;
    private String parametersJson;
    private LocalDateTime createTime;
}