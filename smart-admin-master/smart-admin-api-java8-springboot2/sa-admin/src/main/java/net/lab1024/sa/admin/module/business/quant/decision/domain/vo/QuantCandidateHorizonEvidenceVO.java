package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 候选池使用的多周期历史验证摘要。 */
@Data
public class QuantCandidateHorizonEvidenceVO {
    private Integer holdingDays;
    private LocalDate evidenceStartDate;
    private LocalDate evidenceEndDate;
    private LocalDate dataCutoffDate;
    private String sampleNature = "HISTORICAL_VALIDATION";
    private String disclaimer = "历史验证只说明过去样本中的统计表现，不代表未来收益或确定性价格预测。";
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
