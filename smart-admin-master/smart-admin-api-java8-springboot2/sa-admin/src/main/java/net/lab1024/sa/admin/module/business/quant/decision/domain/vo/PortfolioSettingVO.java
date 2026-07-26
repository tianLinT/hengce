package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class PortfolioSettingVO {
    private BigDecimal totalCapital;
    private BigDecimal maxTotalPositionPct;
    private BigDecimal maxSinglePositionPct;
    private BigDecimal riskBudgetPct;
    private String riskProfile;
}
