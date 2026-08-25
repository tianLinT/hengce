package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 因子分层收益验证结果。
 */
@Data
public class FactorLayerValidationResultVO {
    private String securityType;
    private Long strategyVersionId;
    private String strategyVersionName;
    private LocalDate startDate;
    private LocalDate endDate;
    private String adjustType;
    private Integer sampleSecurityCount;
    private Integer holdingDays;
    private Integer layerCount;
    private Integer totalObservationCount;
    private String conclusion;
    private String note;
    private List<FactorLayerItemVO> factors = new ArrayList<>();
    private List<FactorCorrelationVO> correlations = new ArrayList<>();
    /** 按行业、风格、流动性代理分组观察综合评分分层是否稳定。 */
    private List<GroupStabilityVO> groupStabilities = new ArrayList<>();
    /** 当前验证口径附近的小扰动结果，用于识别是否只对单一参数有效。 */
    private List<ParameterSensitivityVO> parameterSensitivities = new ArrayList<>();
    /** 只要周边关键场景方向反转或样本不足，即提示存在参数敏感性风险。 */
    private Boolean parameterSensitivityRisk = false;

    @Data
    public static class FactorLayerItemVO {
        private String factorCode;
        private String factorName;
        private Integer observationCount;
        private BigDecimal topLayerReturnPct;
        private BigDecimal bottomLayerReturnPct;
        private BigDecimal spreadPct;
        private String conclusion;
        private List<LayerBucketVO> layers = new ArrayList<>();
    }


    @Data
    public static class GroupStabilityVO {
        private String dimensionType;
        private String dimensionName;
        private String groupCode;
        private String groupName;
        private Integer observationCount;
        private BigDecimal topLayerReturnPct;
        private BigDecimal bottomLayerReturnPct;
        private BigDecimal spreadPct;
        private String conclusion;
    }

    @Data
    public static class ParameterSensitivityVO {
        private String scenarioCode;
        private String scenarioName;
        private Integer holdingDays;
        private Integer layerCount;
        private Integer sampleLimit;
        private Integer observationCount;
        private BigDecimal spreadPct;
        private BigDecimal deltaFromBasePct;
        private Boolean stableFlag;
        private String conclusion;
    }    @Data
    public static class FactorCorrelationVO {
        private String factorA;
        private String factorAName;
        private String factorB;
        private String factorBName;
        private Integer observationCount;
        /** Pearson 线性相关系数，容易受极端值影响。 */
        private BigDecimal coefficient;
        /** Spearman 秩相关系数，更关注排序关系，能降低极端值影响。 */
        private BigDecimal spearmanCoefficient;
        private String conclusion;
        private String spearmanConclusion;
    }

    @Data
    public static class LayerBucketVO {
        /** 1 为最高分组。 */
        private Integer layerNo;
        private String layerName;
        private Integer sampleCount;
        private BigDecimal avgScore;
        private BigDecimal avgForwardReturnPct;
    }
}
