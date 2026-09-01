package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 动态因子权重的逐项证据，用于解释推荐权重而不是直接启用策略。 */
@Data
public class FactorWeightEvidenceVO {
    private String factorCode;
    private String factorName;
    private Integer baseWeight;
    private Integer recommendedWeight;
    private Integer weightChange;
    /** 0-100，50附近代表中性证据。 */
    private BigDecimal evidenceScore = BigDecimal.ZERO;
    /** 0-100，样本越充分越接近100。 */
    private BigDecimal shrinkageRatioPct = BigDecimal.ZERO;
    private Integer validDateCount;
    private BigDecimal rankIcMean;
    private BigDecimal icir;
    private BigDecimal positiveIcRatePct;
    private BigDecimal netSpreadPct;
    private BigDecimal correlationPenaltyPct = BigDecimal.ZERO;
    /** AVAILABLE/INSUFFICIENT/MISSING。 */
    private String evidenceStatus;
    private String conclusion;
    private List<WindowEvidenceVO> windowEvidences = new ArrayList<>();

    @Data
    public static class WindowEvidenceVO {
        private Integer windowDays;
        private Integer validDateCount;
        private BigDecimal rankIcMean;
        private BigDecimal icir;
        private BigDecimal positiveIcRatePct;
        private Boolean adopted;
        private String note;
    }
}
