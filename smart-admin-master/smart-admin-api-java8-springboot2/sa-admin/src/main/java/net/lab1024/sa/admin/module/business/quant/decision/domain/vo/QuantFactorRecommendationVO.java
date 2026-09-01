package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 因子参数推荐方案，仅作为观察版本候选，不自动启用。 */
@Data
public class QuantFactorRecommendationVO {
    /** ROBUST/BALANCED/AGGRESSIVE */
    private String profileCode;
    private String profileName;
    private String summary;
    private String suitableMarket;
    private String riskLevel;
    private BigDecimal evidenceScore = BigDecimal.ZERO;
    private BigDecimal avgLayerSpreadPct = BigDecimal.ZERO;
    private Integer positiveEvidenceCount = 0;
    private Integer evidenceCount = 0;
    private QuantFactorConfigEntity proposedConfig;
    private QuantFactorRecommendationBacktestVO backtest;
    private QuantFactorRecommendationBacktestVO outOfSampleBacktest;
    private List<FactorWeightEvidenceVO> factorEvidences = new ArrayList<>();
    private LocalDate dataCutoffDate;
    private LocalDate trainingStartDate;
    private LocalDate trainingEndDate;
    private String methodVersion;
    private String codeVersion;
    private Boolean observationOnly = true;
    private List<String> reasons = new ArrayList<>();
    private List<String> riskTags = new ArrayList<>();
    private List<String> nextSteps = new ArrayList<>();
}


