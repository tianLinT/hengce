package net.lab1024.sa.admin.module.business.quant.intraday.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 盘中分钟策略配置版本，历史版本只读保留。 */
@Data
@TableName("t_quant_intraday_strategy_config")
public class QuantIntradayStrategyConfigEntity {
    @TableId(type = IdType.AUTO)
    private Long configId;
    private Integer versionNo;
    private String versionName;
    private Boolean activeFlag;
    private Boolean shadowModeFlag;
    private String mainPeriod;
    private Integer confirmBars;
    private Integer cooldownMinutes;
    private Integer freshnessSeconds;
    private Integer vwapWeight;
    private Integer trendWeight;
    private Integer momentumWeight;
    private Integer volumeWeight;
    private Integer openingRangeWeight;
    private Integer relativeStrengthWeight;
    private Integer riskWeight;
    private Integer buyScore;
    private Integer addScore;
    private Integer reduceScore;
    private Integer sellScore;
    private BigDecimal maxVwapDeviationPct;
    private LocalTime vwapEnableTime;
    private BigDecimal minVolumeProgressPct;
    private BigDecimal minAvgMinuteAmount;
    private BigDecimal maxParticipationPct;
    private Integer resumeWarmupBars;
    private BigDecimal maxIntradayDrawdownPct;
    private Long createdBy;
    private String changeReason;
    private Long evidenceReplayRunId;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

