package net.lab1024.sa.admin.module.business.quant.intraday.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 最近分钟回放统计，用于观察不同策略参数在不同日内行情环境下的表现。 */
@Data
public class QuantIntradayReplayStatsVO {
    private Integer totalRuns;
    private Integer successRuns;
    private Integer configCount;
    private List<ConfigStat> configStats = new ArrayList<>();
    private List<MarketStat> marketStats = new ArrayList<>();
    private String message;

    @Data
    public static class ConfigStat {
        private Long configId;
        private Integer versionNo;
        private String versionName;
        private Boolean activeFlag;
        private Integer sampleCount;
        private Integer successCount;
        private Integer buySignalTotal;
        private Integer reduceSignalTotal;
        private Integer exitSignalTotal;
        private BigDecimal avgReturnPct;
        private BigDecimal avgNetReturnPct;
        private BigDecimal winRatePct;
        private BigDecimal bestReturnPct;
        private BigDecimal worstReturnPct;
        private BigDecimal avgMaePct;
        private BigDecimal avgMfePct;
        private BigDecimal totalFeeCostPct;
        private BigDecimal totalSlippageCostPct;
        private BigDecimal crossDayCompoundedNetReturnPct;
        private BigDecimal crossDayMaxDrawdownPct;
        private Integer crossDayCount;
        private Integer upMarketCount;
        private Integer sidewaysMarketCount;
        private Integer downMarketCount;
        private Integer noFillCount;
    }

    @Data
    public static class MarketStat {
        private String marketEnvironment;
        private String marketEnvironmentName;
        private Integer sampleCount;
        private Integer successCount;
        private BigDecimal avgReturnPct;
        private BigDecimal avgNetReturnPct;
        private BigDecimal winRatePct;
    }
}
