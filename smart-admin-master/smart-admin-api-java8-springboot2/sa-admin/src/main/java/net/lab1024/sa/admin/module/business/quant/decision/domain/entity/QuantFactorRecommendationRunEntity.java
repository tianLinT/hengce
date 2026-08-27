package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 因子参数推荐运行记录，用于追踪每次推荐的证据、风险标签和候选参数。 */
@Data
@TableName("t_quant_factor_recommendation_run")
public class QuantFactorRecommendationRunEntity {
    @TableId(type = IdType.AUTO)
    private Long runId;
    private Long employeeId;
    private Long activeVersionId;
    private String activeVersionName;
    private Integer evidenceCount;
    private Integer positiveEvidenceCount;
    private BigDecimal avgLayerSpreadPct;
    private BigDecimal evidenceScore;
    private String evidenceSummary;
    private String riskTagsJson;
    private String anchorConfigJson;
    private String recommendationJson;
    private LocalDateTime createTime;
}
