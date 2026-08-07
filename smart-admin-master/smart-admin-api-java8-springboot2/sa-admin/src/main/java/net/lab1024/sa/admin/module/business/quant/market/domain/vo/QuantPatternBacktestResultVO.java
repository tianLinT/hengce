package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** K线形态严格按历史可见数据运行的事件回测结果。 */
@Data
public class QuantPatternBacktestResultVO {
    private Long runId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String period;
    private String adjustType;
    private String configVersion;
    private LocalDate startDate;
    private LocalDate endDate;
    private LocalDate dataCutoffDate;
    private Integer forwardBars;
    private Integer minConfidence;
    private Integer sampleCount;
    private Integer targetHitCount;
    private Integer invalidatedCount;
    private Integer horizonCount;
    private Integer unresolvedCount;
    private BigDecimal hitRatePct;
    private BigDecimal averageDirectionReturnPct;
    private BigDecimal payoffRatio;
    private BigDecimal maxDrawdownPct;
    private BigDecimal falseBreakoutRatePct;
    private Integer windowCount;
    private Integer qualifiedWindowCount;
    /** NO_SIGNAL、NEED_MORE_DATA、UNSTABLE、READY_FOR_CONFIG_REVIEW。 */
    private String conclusion;
    private String conclusionLabel;
    private String description;
    private String pointInTimeNote;
    private List<QuantPatternBacktestEventVO> events = new ArrayList<>();
    private List<QuantPatternBacktestWindowVO> windows = new ArrayList<>();
}