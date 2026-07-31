package net.lab1024.sa.admin.module.business.quant.intraday.domain.form;

import lombok.Data;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalTime;

/** 新建盘中策略配置版本表单。 */
@Data
public class QuantIntradayConfigSaveForm {
    @NotBlank(message = "版本名称不能为空") private String versionName;
    @NotNull(message = "影子模式不能为空") private Boolean shadowModeFlag;
    private String mainPeriod = "5";
    @Min(1) @Max(6) private Integer confirmBars = 2;
    @Min(0) @Max(120) private Integer cooldownMinutes = 15;
    @Min(30) @Max(900) private Integer freshnessSeconds = 120;
    private Integer vwapWeight = 20;
    private Integer trendWeight = 15;
    private Integer momentumWeight = 15;
    private Integer volumeWeight = 15;
    private Integer openingRangeWeight = 10;
    private Integer relativeStrengthWeight = 10;
    private Integer riskWeight = 15;
    @Min(1) @Max(100) private Integer buyScore = 72;
    @Min(1) @Max(100) private Integer addScore = 78;
    @Min(1) @Max(100) private Integer reduceScore = 48;
    @Min(1) @Max(100) private Integer sellScore = 35;
    private BigDecimal maxVwapDeviationPct = new BigDecimal("2.50");
    private LocalTime vwapEnableTime = LocalTime.of(9, 45);
    private BigDecimal minVolumeProgressPct = new BigDecimal("5.00");
    private BigDecimal minAvgMinuteAmount = new BigDecimal("100000.00");
    private BigDecimal maxParticipationPct = new BigDecimal("5.00");
    @Min(0) @Max(20) private Integer resumeWarmupBars = 3;
    private BigDecimal maxIntradayDrawdownPct = new BigDecimal("3.00");
    private String changeReason;
    private Long evidenceReplayRunId;
}

