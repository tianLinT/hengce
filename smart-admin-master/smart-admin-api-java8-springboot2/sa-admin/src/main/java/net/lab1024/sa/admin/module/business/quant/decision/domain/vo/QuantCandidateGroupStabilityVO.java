package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 行业、风格或市场环境下的候选评分稳定性摘要。 */
@Data
public class QuantCandidateGroupStabilityVO {
    private String dimensionType;
    private String dimensionName;
    private String groupName;
    private Integer observationCount;
    private BigDecimal netSpreadPct;
    private String stabilityStatus;
}
