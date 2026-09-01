package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 单只候选在一个预测周期下的证据加权分。 */
@Data
public class QuantCandidateHorizonScoreVO {
    private Integer holdingDays;
    private BigDecimal score;
    private BigDecimal evidenceCoveragePct;
    private String evidenceStatus;
}
