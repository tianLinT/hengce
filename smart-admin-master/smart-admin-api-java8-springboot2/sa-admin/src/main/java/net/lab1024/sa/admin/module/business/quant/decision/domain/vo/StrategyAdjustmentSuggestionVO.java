package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
public class StrategyAdjustmentSuggestionVO {
    private String issue;
    private String reason;
    private List<String> adjustments = new ArrayList<>();
    private String expectedEffect;
    private Boolean applicable;
    private Boolean validated;
    private BigDecimal validationScoreImprovement;
    private String validationSummary;
    private QuantFactorConfigEntity proposedConfig;
}
