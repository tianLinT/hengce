package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 候选池使用的多周期历史验证摘要。 */
@Data
public class QuantCandidateHorizonEvidenceVO {
    private Integer holdingDays;
    private Integer validDateCount;
    private Integer topKCount;
    private BigDecimal topKGrossReturnPct;
    private BigDecimal topKNetReturnPct;
    private BigDecimal topKTurnoverPct;
    private BigDecimal rankIcMean;
    private BigDecimal icir;
    private String evidenceStatus;
    private String conclusion;
}
