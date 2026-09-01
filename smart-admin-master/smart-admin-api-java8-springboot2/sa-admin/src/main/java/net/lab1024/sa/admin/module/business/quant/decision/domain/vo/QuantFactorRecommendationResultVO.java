package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 因子参数推荐结果。 */
@Data
public class QuantFactorRecommendationResultVO {
    private Long recommendationRunId;
    private LocalDateTime generatedTime;
    private String evidenceSummary;
    private String activeVersionName;
    private LocalDate dataCutoffDate;
    private LocalDate trainingStartDate;
    private LocalDate trainingEndDate;
    private String methodVersion;
    private String codeVersion;
    private Boolean observationOnly = true;
    private List<QuantFactorRecommendationVO> recommendations = new ArrayList<>();
}
