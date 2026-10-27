package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 行业均衡样本预览。 */
@Data
public class QuantPatternSamplePreviewVO {
    private Integer candidateCount;
    private Integer industryCount;
    private Integer targetCount;
    private String ruleVersion;
    private Long randomSeed;
    private List<IndustryCount> industries = new ArrayList<>();

    @Data
    public static class IndustryCount {
        private String industryName;
        private Integer candidateCount;
        private Integer selectedCount;
    }
}
