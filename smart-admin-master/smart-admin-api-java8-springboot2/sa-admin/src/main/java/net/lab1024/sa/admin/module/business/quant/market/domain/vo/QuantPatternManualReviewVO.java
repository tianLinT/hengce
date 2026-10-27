package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** K线形态人工复核留痕保存结果。 */
@Data
public class QuantPatternManualReviewVO {

    private Boolean storageAvailable = true;
    private String message;
    private Long reviewId;
    private LocalDate analysisDate;
    private String reviewConclusion;
    private String reviewConclusionLabel;
    private String reliabilityStatus;
    private String reliabilityLabel;
    private LocalDateTime updateTime;

    public static QuantPatternManualReviewVO unavailable(String message) {
        QuantPatternManualReviewVO vo = new QuantPatternManualReviewVO();
        vo.setStorageAvailable(false);
        vo.setMessage(message);
        return vo;
    }
}
