package net.lab1024.sa.admin.module.business.quant.market.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * K线形态研判参数。
 *
 * <p>该配置与多因子策略、盘中策略完全隔离。所有字段均有稳健默认值，未配置YAML或未执行升级SQL时
 * 也能正常运行。参数版本会随每次研判结果返回，用于结果复核与后续回测。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "quant.pattern-strategy")
public class QuantPatternStrategyConfig {

    /** 当前默认参数版本。 */
    private String version = "PATTERN-P1-20260807.2";
    /** 日线摆动点左右窗口。 */
    private int swingWindowDay = 3;
    /** 周线摆动点左右窗口。 */
    private int swingWindowWeek = 2;
    /** 月线摆动点左右窗口。 */
    private int swingWindowMonth = 1;
    /** 日线相邻摆动点最小振幅。 */
    private double minSwingPctDay = 0.025D;
    /** 周线相邻摆动点最小振幅。 */
    private double minSwingPctWeek = 0.04D;
    /** 月线相邻摆动点最小振幅。 */
    private double minSwingPctMonth = 0.06D;
    /** 最小振幅相对ATR的倍数。 */
    private double minSwingAtrMultiplier = 1.15D;
    /** 形态首个关键点之前用于判断趋势的K线数量。 */
    private int preTrendLookback = 20;
    /** 前置趋势累计归一化斜率下限。 */
    private double preTrendMinSlopePct = 0.035D;
    /** 前置趋势方向不匹配时扣减的形态强度。 */
    private int preTrendPenalty = 18;
    /** 有效突破所需ATR缓冲倍数。 */
    private double breakoutAtrMultiplier = 0.35D;
    /** 有效突破的最低百分比缓冲。 */
    private double breakoutMinPct = 0.003D;
    /** 进入已确认状态所需连续收盘站稳根数。 */
    private int confirmationBars = 2;
    /** 日线确认根数；小于1时回退到通用确认根数。 */
    private int confirmationBarsDay = 2;
    /** 周线确认根数；小于1时回退到通用确认根数。 */
    private int confirmationBarsWeek = 2;
    /** 月线确认根数；小于1时回退到通用确认根数。 */
    private int confirmationBarsMonth = 1;
    /** 日线突破ATR缓冲倍数；小于0时回退到通用倍数。 */
    private double breakoutAtrMultiplierDay = 0.35D;
    /** 周线突破ATR缓冲倍数；小于0时回退到通用倍数。 */
    private double breakoutAtrMultiplierWeek = 0.4D;
    /** 月线突破ATR缓冲倍数；小于0时回退到通用倍数。 */
    private double breakoutAtrMultiplierMonth = 0.45D;
    /** 高波动环境额外增加的确认根数。 */
    private int highVolatilityExtraConfirmationBars = 1;
    /** 高波动环境额外增加的突破ATR缓冲倍数。 */
    private double highVolatilityBreakoutAtrExtra = 0.15D;
    /** 软失效边界相对确认位的ATR缓冲倍数。 */
    private double softFailureAtrMultiplier = 0.15D;
    /** 向上突破有效放量下限。 */
    private double upVolumeRatioMin = 1.2D;
    /** 向上突破异常巨量上限。 */
    private double upVolumeRatioMax = 3.5D;
    /** 两个形态覆盖区间被视为高度重叠的比例。 */
    private double overlapThreshold = 0.72D;
    /** 形态左右时间跨度的最低对称度。 */
    private double minStructureTimeSymmetry = 0.28D;
    /** 形态相邻腿段最长与最短周期数的最大比值。 */
    private double maxStructureLegRatio = 4D;
    /** 目标区被视为明显超越时使用的ATR缓冲倍数。 */
    private double targetOvershootAtrMultiplier = 1D;
    /** 日线形态达到目标后保留为“目标完成”的周期数。 */
    private int targetExhaustionBarsDay = 10;
    /** 周线形态达到目标后保留为“目标完成”的周期数。 */
    private int targetExhaustionBarsWeek = 6;
    /** 月线形态达到目标后保留为“目标完成”的周期数。 */
    private int targetExhaustionBarsMonth = 3;
    /** 日线确认信号尚未到达目标时的最大有效周期数。 */
    private int staleBarsDay = 45;
    /** 周线确认信号尚未到达目标时的最大有效周期数。 */
    private int staleBarsWeek = 20;
    /** 月线确认信号尚未到达目标时的最大有效周期数。 */
    private int staleBarsMonth = 10;
    /** 情景第一个未来节点距当前价允许的最大ATR倍数。 */
    private double maxScenarioFirstStepAtr = 6D;
    /** 形态后续底部或右肩相对前一关键点的最大缩量比。 */
    private double structureVolumeRatioMax = 0.9D;
    /** 正常量价证据的加分。 */
    private int volumeEvidenceBonus = 4;
    /** 量价不匹配或异常巨量的扣分。 */
    private int volumeRiskPenalty = 6;
    /** 确认边界附近未回补突破缺口的加分。 */
    private int gapBreakoutBonus = 4;
    /** 衰竭缺口候选的扣分。 */
    private int gapExhaustionPenalty = 8;
    /** 历史关键支撑/压力的最大回看周期数。 */
    private int targetLevelLookback = 120;
    /** 关键支撑/压力至少需要的触碰次数。 */
    private int targetLevelMinTouches = 2;
    /** 聚合关键价位时允许的最大价格偏差。 */
    private double targetLevelTolerancePct = 0.012D;
    /** 聚合关键价位时允许的ATR偏差倍数。 */
    private double targetLevelToleranceAtr = 0.5D;
    /** 市场环境判断回看周期数。 */
    private int marketRegimeLookback = 40;
    /** 被识别为趋势环境所需的归一化斜率。 */
    private double marketTrendSlopePct = 0.04D;
    /** ATR波动率达到该百分比时标记为高波动。 */
    private double highVolatilityAtrPct = 4.5D;
    /** 日线最低平均成交额，低于该值时标记为低流动性。 */
    private double minAverageAmountDay = 30000000D;
    /** 周线最低平均成交额。 */
    private double minAverageAmountWeek = 150000000D;
    /** 月线最低平均成交额。 */
    private double minAverageAmountMonth = 600000000D;
    /** 震荡环境额外需要的收盘确认根数。 */
    private int rangeExtraConfirmationBars = 1;
    /** 形态方向与趋势环境一致时的加分。 */
    private int marketAlignmentBonus = 5;
    /** 形态方向与趋势环境相反时的扣分。 */
    private int marketConflictPenalty = 10;
    /** 高波动环境扣分。 */
    private int highVolatilityPenalty = 6;
    /** 低流动性环境扣分。 */
    private int lowLiquidityPenalty = 8;
    /** 是否启用市场环境过滤。 */
    private boolean marketRegimeFilterEnabled = true;
    /** 大周期趋势判断回看周期数。 */
    private int higherPeriodLookback = 20;
    /** 大周期被识别为趋势所需的归一化斜率。 */
    private double higherPeriodTrendSlopePct = 0.035D;
    /** 大小周期方向一致时的加分。 */
    private int higherPeriodAlignmentBonus = 4;
    /** 大小周期方向冲突时的扣分。 */
    private int higherPeriodConflictPenalty = 8;
    /** 是否启用大周期趋势过滤。 */
    private boolean higherPeriodFilterEnabled = true;
    /** 单个滚动验证窗口要求的最低有效样本数。 */
    private int backtestMinWindowSamples = 3;
    /** 样本外窗口最低目标命中率百分比。 */
    private double backtestMinHitRatePct = 45D;
    /** 样本外窗口最低平均方向收益百分比。 */
    private double backtestMinAverageReturnPct = 0D;
    /** 样本外窗口最大事件序列回撤百分比。 */
    private double backtestMaxDrawdownPct = 15D;
    /** 样本外窗口最大硬失效率百分比。 */
    private double backtestMaxFalseBreakoutPct = 35D;

    /** 返回指定周期的摆动窗口。 */
    public int swingWindow(String period) {
        return "month".equals(period) ? swingWindowMonth : "week".equals(period) ? swingWindowWeek : swingWindowDay;
    }

    /** 返回指定周期的最小摆动振幅。 */
    public double minSwingPct(String period) {
        return "month".equals(period) ? minSwingPctMonth : "week".equals(period) ? minSwingPctWeek : minSwingPctDay;
    }

    /** 返回按周期及波动率分层后的确认根数。 */
    public int confirmationBars(String period, double atrPercent) {
        int periodValue = "month".equals(period) ? confirmationBarsMonth
                : "week".equals(period) ? confirmationBarsWeek : confirmationBarsDay;
        int base = periodValue > 0 ? periodValue : confirmationBars;
        return Math.max(1, base + (atrPercent >= highVolatilityAtrPct
                ? Math.max(0, highVolatilityExtraConfirmationBars) : 0));
    }

    /** 返回按周期及波动率分层后的突破ATR缓冲倍数。 */
    public double breakoutAtrMultiplier(String period, double atrPercent) {
        double periodValue = "month".equals(period) ? breakoutAtrMultiplierMonth
                : "week".equals(period) ? breakoutAtrMultiplierWeek : breakoutAtrMultiplierDay;
        double base = periodValue >= 0D ? periodValue : breakoutAtrMultiplier;
        return Math.max(0D, base + (atrPercent >= highVolatilityAtrPct
                ? Math.max(0D, highVolatilityBreakoutAtrExtra) : 0D));
    }
    /** 返回达到目标后进入耗尽状态所需的周期数。 */
    public int targetExhaustionBars(String period) {
        return "month".equals(period) ? targetExhaustionBarsMonth
                : "week".equals(period) ? targetExhaustionBarsWeek : targetExhaustionBarsDay;
    }

    /** 返回已确认但未到达目标时的最大有效周期数。 */
    public int staleBars(String period) {
        return "month".equals(period) ? staleBarsMonth : "week".equals(period) ? staleBarsWeek : staleBarsDay;
    }

    /** 返回指定周期的最低平均成交额。 */
    public double minAverageAmount(String period) {
        return "month".equals(period) ? minAverageAmountMonth
                : "week".equals(period) ? minAverageAmountWeek : minAverageAmountDay;
    }}
