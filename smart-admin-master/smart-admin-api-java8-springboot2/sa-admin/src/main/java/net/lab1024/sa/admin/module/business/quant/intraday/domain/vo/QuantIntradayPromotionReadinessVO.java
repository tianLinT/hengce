package net.lab1024.sa.admin.module.business.quant.intraday.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 影子盘中策略转为正式展示前的回放证据审计。 */
@Data
public class QuantIntradayPromotionReadinessVO {
    private Boolean ready;
    private Long evidenceReplayRunId;
    private Long sourceConfigId;
    private Integer distinctSuccessSamples;
    private Integer outcomeSamples;
    private BigDecimal overallAvgNetReturnPct;
    private Integer confirmedOutcomeSamples;
    private BigDecimal confirmedAvgNetReturnPct;
    private BigDecimal confirmedWinRatePct;
    private Integer rejectedOutcomeSamples;
    private BigDecimal rejectedAvgNetReturnPct;
    private BigDecimal rejectedWinRatePct;
    private Integer unavailableOutcomeSamples;
    private BigDecimal confirmationNetLiftPct;
    private List<String> failures = new ArrayList<>();
    private String message;
}
