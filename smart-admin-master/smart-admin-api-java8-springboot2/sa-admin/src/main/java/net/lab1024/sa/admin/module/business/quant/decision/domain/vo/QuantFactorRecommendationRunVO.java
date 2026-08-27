package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 因子参数推荐运行记录摘要。 */
@Data
public class QuantFactorRecommendationRunVO {
    private Long runId;
    private String activeVersionName;
    private Integer evidenceCount;
    private Integer positiveEvidenceCount;
    private BigDecimal avgLayerSpreadPct;
    private BigDecimal evidenceScore;
    private String evidenceSummary;
    private List<String> riskTags = new ArrayList<>();
    private Integer recommendationCount;
    private LocalDateTime createTime;
}
