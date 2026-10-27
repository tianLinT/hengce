package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** K线形态人工复核留痕前向表现汇总。 */
@Data
public class QuantPatternManualReviewSummaryVO {

    private Boolean storageAvailable = true;
    /** 查询前的原始留痕数，便于前端说明筛选影响。 */
    private Integer sourceCount = 0;
    /** 应用筛选后的留痕数。 */
    private Integer filteredCount = 0;
    private Integer totalCount = 0;
    private Integer matured5Count = 0;
    private Integer matured10Count = 0;
    private Integer matured20Count = 0;
    private Integer pendingCount = 0;
    private Integer qualifiedGroupCount = 0;
    private String qualityConclusion;
    private String qualityNote;
    private String conclusion;
    private String note;
    private List<PatternGroup> groups = new ArrayList<>();

    @Data
    public static class PatternGroup {
        private String patternType;
        private String patternName;
        private String direction;
        private String reviewConclusion;
        private String reliabilityStatus;
        private String reliabilityLabel;
        private Integer sampleCount = 0;
        private Integer matured5Count = 0;
        private BigDecimal hitRate5Pct;
        private BigDecimal averageDirectionReturn5Pct;
        private Integer matured10Count = 0;
        private BigDecimal hitRate10Pct;
        private BigDecimal averageDirectionReturn10Pct;
        private Integer matured20Count = 0;
        private BigDecimal hitRate20Pct;
        private BigDecimal averageDirectionReturn20Pct;
        private Boolean qualified = false;
        private Boolean riskFlag = false;
        private String qualityLabel;
        private String qualityNote;
    }

    public static QuantPatternManualReviewSummaryVO unavailable(String note) {
        QuantPatternManualReviewSummaryVO vo = new QuantPatternManualReviewSummaryVO();
        vo.setStorageAvailable(false);
        vo.setNote(note);
        return vo;
    }
}
