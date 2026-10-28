package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * K线形态研判结果。
 *
 * <p>结果表达条件化情景，不代表确定收益或自动交易指令。</p>
 */
@Data
public class QuantPatternAnalysisVO {

    /** 本次研判对应的标的主数据，用于将行业/概念上下文与价格形态明确区分。 */
    private Long securityId;
    private String industryName;
    private String conceptNames;
    /** AVAILABLE、CONCEPT_UNAVAILABLE、INDUSTRY_UNAVAILABLE。仅用于展示和诊断，不参与形态评分。 */
    private String marketContextStatus;
    private String marketContextNote;

    /** DETECTED、REGIME_ONLY、INSUFFICIENT_DATA。 */
    private String status;
    /** 形态编码，例如 HEAD_SHOULDERS_TOP。 */
    private String patternType;
    /** 中文形态名称。 */
    private String patternName;
    /** BULLISH、BEARISH、NEUTRAL。 */
    private String direction;
    /** FORMING、BREAKOUT_PENDING、CONFIRMED、TARGET_REACHED、TARGET_OVERSHOT、EXHAUSTED、STALE、FALSE_BREAKOUT、INVALIDATED、WATCH。 */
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
    /** 基于历史验证样本池给出的可信等级，不参与自动交易。 */
    private PatternReliability patternReliability = new PatternReliability();
    /** 人工复核清单结论：READY / OBSERVE / RISK / NO_PATTERN。 */
    private String reviewConclusion = "OBSERVE";
    private String reviewConclusionLabel = "继续观察";
    /** 用于人工复核当前形态能否进入候选讨论，不参与自动交易。 */
    private List<PatternReviewItem> reviewChecklist = new ArrayList<>();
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
    /** 从有效确认到最新K线已经经过的周期数。 */
    private Integer barsSinceConfirmation;
    /** 从首次到达目标区到最新K线已经经过的周期数。 */
    private Integer barsSinceTargetReached;
    private BigDecimal invalidationPrice;
    /** 跌回/站回确认区域后的观察降级边界。 */
    private BigDecimal softInvalidationPrice;
    /** 形态彻底作废的价格边界。 */
    private BigDecimal hardInvalidationPrice;
    private BigDecimal targetPriceLow;
    private BigDecimal targetPriceHigh;
    /** 按形态高度和ATR计算、未经历史关键位修正的理论目标下沿。 */
    private BigDecimal theoreticalTargetPriceLow;
    /** 按形态高度和ATR计算、未经历史关键位修正的理论目标上沿。 */
    private BigDecimal theoreticalTargetPriceHigh;
    /** 考虑历史支撑/压力后的保守第一目标位。 */
    private BigDecimal firstTargetPrice;
    /** 第一目标位的计算依据。 */
    private String targetAdjustmentReason;
    /** UPTREND、DOWNTREND、RANGE、DISABLED。 */
    private String marketRegime;
    /** 市场环境对形态强度的净调整分。 */
    private Integer marketRegimeAdjustment;
    /** 是否属于高波动环境。 */
    private Boolean highVolatilityFlag;
    /** 是否属于低流动性环境；null表示成交额数据不足。 */
    private Boolean lowLiquidityFlag;
    /** 用于共振校验的大周期，日线对应周线、周线对应月线。 */
    private String higherPeriod;
    /** UPTREND、DOWNTREND、RANGE。 */
    private String higherPeriodTrend;
    /** ALIGNED、CONFLICT、NEUTRAL、INSUFFICIENT、DISABLED、NOT_APPLICABLE。 */
    private String higherPeriodStatus;
    /** 大周期共振对形态强度的净调整分。 */
    private Integer higherPeriodAdjustment;
    /** FACTOR_ALIGNED、FACTOR_CONFLICT、FACTOR_WEAK_SUPPORT、FACTOR_NEUTRAL、INSUFFICIENT、ERROR、NOT_APPLICABLE。 */
    private String factorAlignmentStatus;
    /** 日线多因子当前动作，例如BUY/ADD/HOLD/REDUCE/SELL/WAIT。 */
    private String factorAction;
    /** 日线多因子当前动作中文说明。 */
    private String factorActionLabel;
    /** 日线多因子综合评分。 */
    private Integer factorScore;
    /** 日线多因子置信说明。 */
    private String factorConfidence;
    /** 日线多因子数据截止日期。 */
    private LocalDate factorQuoteDate;
    /** 日线多因子使用的策略版本。 */
    private String factorStrategyVersionName;
    /** 形态强度受到日线因子联动后的调节分。 */
    private Integer factorAlignmentAdjustment;
    /** 形态和日线因子联动结论。 */
    private String factorAlignmentNote;
    /** 日K动量复核证据，仅用于研判和风险提示，不直接改变正式推荐分数。 */
    private String momentumStatus;
    private BigDecimal macdDif;
    private BigDecimal macdDea;
    private BigDecimal macdHistogram;
    private String volumeConfirmationStatus;
    private String momentumNote;
    /** 大周期校验实际使用的最后一根已完成K线日期。 */
    private LocalDate higherPeriodLatestTradeDate;
    private BigDecimal riskRewardRatio;
    private BigDecimal atrPercent;
    private Integer sampleSize;
    private List<Anchor> anchors = new ArrayList<>();
    private List<Scenario> scenarios = new ArrayList<>();
    private List<String> evidence = new ArrayList<>();
    private List<String> risks = new ArrayList<>();
    private String disclaimer = "形态研判是条件化概率分析，不构成收益承诺或自动交易指令。";

    /** 当前形态在历史验证样本池中的参考表现。 */
    @Data
    public static class PatternReliability {
        /** TRUSTED / WATCH / INSUFFICIENT / RISKY / NO_SAMPLE / LIFECYCLE_END。 */
        private String reliabilityStatus = "NO_SAMPLE";
        private String reliabilityLabel = "缺少历史样本";
        private String reliabilityNote = "尚未匹配到同类形态历史验证样本，仅可按结构观察。";
        private Integer sampleCount = 0;
        private Integer minimumSampleCount = 20;
        private BigDecimal hitRatePct;
        private BigDecimal averageDirectionReturnPct;
        private BigDecimal falseBreakoutRatePct;
        private String matchedPatternType;
        private String matchedPatternName;
        private String matchedDirection;
        private String matchedMarketRegime;
        private String matchedMarketRegimeLabel;
        private String sourceConclusion;
        /** 历史可信等级实际使用的回测样本区间与最近生成时间。 */
        private LocalDate evidenceStartDate;
        private LocalDate evidenceEndDate;
        private LocalDateTime evidenceGeneratedTime;
        private String sampleNature = "HISTORICAL_PATTERN_EVENTS";
        private String disclaimer = "历史同类形态表现不等于当前形态的未来胜率，情景路径仅在触发条件成立时用于人工复核。";
        /** 为什么给出该可信等级。 */
        private List<String> decisionReasons = new ArrayList<>();
        /** 下一步如何补证据或如何使用该结论。 */
        private List<String> nextActions = new ArrayList<>();
    }

    /** 当前形态进入人工复核前需要逐项检查的条件。 */
    @Data
    public static class PatternReviewItem {
        /** PRICE_STATE / RISK_REWARD / FACTOR_ALIGNMENT / MOMENTUM_CONFIRMATION / HIGHER_PERIOD / HISTORY_SAMPLE / MARKET_RISK。 */
        private String code;
        private String label;
        /** PASS / WATCH / RISK。 */
        private String status;
        private String statusLabel;
        private String note;
    }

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
