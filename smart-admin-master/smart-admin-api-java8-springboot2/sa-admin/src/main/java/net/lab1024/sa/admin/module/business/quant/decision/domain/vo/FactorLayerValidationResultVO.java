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
    public static class FactorCorrelationVO {
        private String factorA;
        private String factorAName;
        private String factorB;
        private String factorBName;
        private Integer observationCount;
        private BigDecimal coefficient;
        private String conclusion;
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
