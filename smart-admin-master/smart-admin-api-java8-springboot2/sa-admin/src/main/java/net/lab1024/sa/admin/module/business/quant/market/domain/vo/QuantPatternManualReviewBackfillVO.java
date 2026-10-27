package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** K线形态复核留痕前向表现回填结果。 */
@Data
public class QuantPatternManualReviewBackfillVO {

    private Boolean storageAvailable = true;
    private Integer scannedCount = 0;
    private Integer updatedCount = 0;
    private Integer matured5Count = 0;
    private Integer matured10Count = 0;
    private Integer matured20Count = 0;
    private Integer pendingCount = 0;
    private Integer skippedCount = 0;
    private String message;
    private List<String> notes = new ArrayList<>();

    public static QuantPatternManualReviewBackfillVO unavailable(String message) {
        QuantPatternManualReviewBackfillVO vo = new QuantPatternManualReviewBackfillVO();
        vo.setStorageAvailable(false);
        vo.setMessage(message);
        return vo;
    }
}
