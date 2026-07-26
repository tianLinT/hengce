package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_rolling_backtest_run")
public class QuantRollingBacktestRunEntity {
    @TableId(type = IdType.AUTO) private Long runId;
    private Long employeeId;
    private Long strategyVersionId;
    private String strategyVersionName;
    private String strategyConfigJson;
    private String poolDescription;
    private Integer securityCount;
    private String benchmarkCode;
    private LocalDate startDate;
    private LocalDate endDate;
    private LocalDate dataCutoffDate;
    private Integer trainingMonths;
    private Integer validationMonths;
    private Integer stepMonths;
    private Integer windowCount;
    private Integer qualifiedWindowCount;
    private BigDecimal averageValidationReturnPct;
    private BigDecimal averageExcessReturnPct;
    private BigDecimal averageMaxDrawdownPct;
    private Boolean sensitivityRisk;
    private String conclusion;
    private String conclusionLabel;
    private String description;
    private String survivorBiasNote;
    private String parametersJson;
    private LocalDateTime createTime;
}
