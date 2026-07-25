package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

@Data
public class SegmentedBacktestResultVO {
    private BatchBacktestResultVO tuningResult;
    private BatchBacktestResultVO validationResult;
    private String conclusion;
    private String conclusionLabel;
    private String description;
}
