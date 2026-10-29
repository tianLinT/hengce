package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class RollingBacktestResultVO {
    private Long runId;
    private Long strategyVersionId;
    private String strategyVersionName;
    /** 本次全部窗口实际使用的统一因子配置指纹。 */
    private String factorConfigFingerprint;
    private String poolDescription;
    private Integer securityCount;
    private String benchmarkCode;
    private String benchmarkName;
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
    private List<RollingBacktestWindowVO> windows = new ArrayList<>();
    private List<RollingBacktestSensitivityVO> sensitivities = new ArrayList<>();
    private List<StrategyAdjustmentSuggestionVO> adjustmentSuggestions = new ArrayList<>();
}
