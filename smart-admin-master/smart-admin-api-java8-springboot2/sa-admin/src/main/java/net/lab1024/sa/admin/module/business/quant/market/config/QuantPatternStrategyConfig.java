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
    private String version = "PATTERN-P0-20260806";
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
    /** 软失效边界相对确认位的ATR缓冲倍数。 */
    private double softFailureAtrMultiplier = 0.15D;
    /** 向上突破有效放量下限。 */
    private double upVolumeRatioMin = 1.2D;
    /** 向上突破异常巨量上限。 */
    private double upVolumeRatioMax = 3.5D;
    /** 两个形态覆盖区间被视为高度重叠的比例。 */
    private double overlapThreshold = 0.72D;
    /** 是否启用市场环境过滤。 */
    private boolean marketRegimeFilterEnabled = false;
    /** 是否启用大周期趋势过滤。 */
    private boolean higherPeriodFilterEnabled = false;

    /** 返回指定周期的摆动窗口。 */
    public int swingWindow(String period) {
        return "month".equals(period) ? swingWindowMonth : "week".equals(period) ? swingWindowWeek : swingWindowDay;
    }

    /** 返回指定周期的最小摆动振幅。 */
    public double minSwingPct(String period) {
        return "month".equals(period) ? minSwingPctMonth : "week".equals(period) ? minSwingPctWeek : minSwingPctDay;
    }
}
