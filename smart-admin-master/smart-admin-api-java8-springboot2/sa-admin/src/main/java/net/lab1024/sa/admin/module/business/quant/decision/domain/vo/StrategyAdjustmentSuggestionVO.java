package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import java.util.ArrayList;
import java.util.List;

@Data
public class StrategyAdjustmentSuggestionVO {
    private String issue;
    private String reason;
    private List<String> adjustments = new ArrayList<>();
    private String expectedEffect;
    private Boolean applicable;
    private QuantFactorConfigEntity proposedConfig;
}
