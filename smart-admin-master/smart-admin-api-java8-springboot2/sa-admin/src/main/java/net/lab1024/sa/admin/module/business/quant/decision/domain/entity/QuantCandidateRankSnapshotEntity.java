package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 收盘候选排名快照，用于连续性、跳变和换手判断。 */
@Data
@TableName("t_quant_candidate_rank_snapshot")
public class QuantCandidateRankSnapshotEntity {
    @TableId(type = IdType.AUTO)
    private Long snapshotId;
    private Long ownerId;
    private String strategyKey;
    private Long strategyVersionId;
    private String securityType;
    private LocalDate quoteDate;
    private Long securityId;
    private String industryName;
    private BigDecimal quoteClose;
    private BigDecimal rawRecommendationScore;
    private BigDecimal multiHorizonScore;
    private BigDecimal stableRecommendationScore;
    private Integer rankNo;
    private Boolean selectedFlag;
    private BigDecimal confidenceScore;
    /** 六因子按实际满分归一化到0-100后的JSON快照。 */
    private String factorScoreJson;
    private Integer observationDays;
    private String stabilityStatus;
    private String invalidationNote;
    private String challengerModelVersion;
    private BigDecimal challengerPredictionPct;
    private BigDecimal challengerConfidence;
    private LocalDate forward5TradeDate;
    private BigDecimal forward5ReturnPct;
    private BigDecimal forward5BenchmarkPct;
    private BigDecimal forward5ExcessPct;
    private String forward5BenchmarkType;
    private LocalDate forward10TradeDate;
    private BigDecimal forward10ReturnPct;
    private BigDecimal forward10BenchmarkPct;
    private BigDecimal forward10ExcessPct;
    private String forward10BenchmarkType;
    private LocalDate forward20TradeDate;
    private BigDecimal forward20ReturnPct;
    private BigDecimal forward20BenchmarkPct;
    private BigDecimal forward20ExcessPct;
    private String forward20BenchmarkType;
    private String outcomeStatus;
    private LocalDateTime outcomeUpdateTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
