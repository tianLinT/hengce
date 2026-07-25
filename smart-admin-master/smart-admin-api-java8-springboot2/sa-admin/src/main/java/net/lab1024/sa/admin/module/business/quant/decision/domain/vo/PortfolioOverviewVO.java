package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
public class PortfolioOverviewVO {
    private PortfolioSettingVO setting;
    private BigDecimal totalPositionAmount;
    private BigDecimal totalMarketValue;
    private BigDecimal totalProfitAmount;
    private BigDecimal totalProfitPct;
    private BigDecimal totalPositionPct;
    private List<PositionVO> positions = new ArrayList<>();
}
