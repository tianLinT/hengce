package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * K线形态研判结果。
 *
 * <p>结果表达条件化情景，不代表确定收益或自动交易指令。</p>
 */
@Data
public class QuantPatternAnalysisVO {

    /** DETECTED、REGIME_ONLY、INSUFFICIENT_DATA。 */
    private String status;
    /** 形态编码，例如 HEAD_SHOULDERS_TOP。 */
    private String patternType;
    /** 中文形态名称。 */
    private String patternName;
    /** BULLISH、BEARISH、NEUTRAL。 */
    private String direction;
    /** FORMING、BREAKOUT_PENDING、CONFIRMED、FALSE_BREAKOUT、INVALIDATED、WATCH。 */
    private String phase;
    /** 与phase一致的明确状态机字段，供新版前端与回测使用。 */
    private String signalState;
    /** 本次研判使用的形态参数版本。 */
    private String configVersion;
    /** MATCHED、MISMATCHED、INSUFFICIENT、NOT_REQUIRED。 */
    private String preTrendStatus;
    /** 形态前置趋势的归一化斜率百分比。 */
    private BigDecimal preTrendSlopePct;
    /** day、week、month。 */
    private String period;
    /** 形态强度，范围0至100，不等同于胜率。 */
    private Integer confidence;
    /** 当前形态与条件的简要结论。 */
    private String summary;
    private LocalDate latestTradeDate;
    private BigDecimal latestPrice;
    private BigDecimal confirmationPrice;
    /** 加入ATR/最低百分比缓冲后的实际突破边界。 */
    private BigDecimal breakoutBoundaryPrice;
    /** 本次采用的突破价格缓冲。 */
    private BigDecimal breakoutBufferPrice;
    /** 进入CONFIRMED所需连续收盘根数。 */
    private Integer requiredConfirmationBars;
    /** 当前已满足的连续收盘根数。 */
    private Integer confirmedBars;
    private BigDecimal invalidationPrice;
    /** 跌回/站回确认区域后的观察降级边界。 */
    private BigDecimal softInvalidationPrice;
    /** 形态彻底作废的价格边界。 */
    private BigDecimal hardInvalidationPrice;
    private BigDecimal targetPriceLow;
    private BigDecimal targetPriceHigh;
    private BigDecimal riskRewardRatio;
    private BigDecimal atrPercent;
    private Integer sampleSize;
    private List<Anchor> anchors = new ArrayList<>();
    private List<Scenario> scenarios = new ArrayList<>();
    private List<String> evidence = new ArrayList<>();
    private List<String> risks = new ArrayList<>();
    private String disclaimer = "形态研判是条件化概率分析，不构成收益承诺或自动交易指令。";

    /** 图形关键点，例如左肩、头部、颈线。 */
    @Data
    public static class Anchor {
        private String key;
        private String label;
        private LocalDate tradeDate;
        private Integer barIndex;
        private BigDecimal price;
        private String role;
    }

    /** 主情景、备选情景或失效情景。 */
    @Data
    public static class Scenario {
        private String code;
        private String name;
        private String direction;
        private String color;
        /** 参考权重，只用于比较多个情景，不代表统计胜率。 */
        private Integer weight;
        private String trigger;
        private String invalidCondition;
        private List<ScenarioPoint> points = new ArrayList<>();
    }

    /** 情景路径节点，futureBars表示相对最新K线向后的周期数。 */
    @Data
    public static class ScenarioPoint {
        private String label;
        private LocalDate tradeDate;
        private Integer barIndex;
        private Integer futureBars;
        private BigDecimal price;
    }
}
