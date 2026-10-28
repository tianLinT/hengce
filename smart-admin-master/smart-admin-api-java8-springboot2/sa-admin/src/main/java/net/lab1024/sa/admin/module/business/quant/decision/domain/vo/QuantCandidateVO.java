package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class QuantCandidateVO {
    private Integer rank;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private String market;
    private String industryName;
    private LocalDate listingDate;
    /** 本次候选评估实际使用的日K数量。 */
    private Integer recentKlineCount;
    /** 是否因已有持仓而保留，供减仓、止损和退出管理。 */
    private Boolean currentHolding;
    /** 持仓标的绕过的新买入门禁；非空时禁止解释为新增买入资格。 */
    private List<String> admissionBypassReasons = new ArrayList<>();
    /** 行业内评分排名，从1开始；行业缺失时按“行业待补充”归组。 */
    private Integer industryRank;
    /** 同行业达到候选条件的标的数量。 */
    private Integer industryCandidateCount;
    private LocalDate quoteDate;
    private LocalDateTime quoteTime;
    private BigDecimal closePrice;
    private BigDecimal currentPrice;
    private BigDecimal changePct;
    private BigDecimal return20Pct;
    private BigDecimal averageAmount20;
    private Integer totalScore;
    /** 本批冻结因子配置的SHA-256指纹，用于跨入口一致性审计。 */
    private String factorConfigFingerprint;
    /** 旧绝对总分，保留用于新旧口径对照。 */
    private Integer absoluteScore;
    /** 行业中性化后的正式推荐分，0-100。 */
    private BigDecimal recommendationScore;
    /** P0-B 横截面原始推荐分，稳定性调整前保留用于审计。 */
    private BigDecimal rawRecommendationScore;
    /** 5/10/20 日历史证据加权后的候选分。 */
    private BigDecimal multiHorizonScore;
    /** 加入连续性和换手惩罚后的最终稳定分。 */
    private BigDecimal stabilityAdjustedScore;
    private BigDecimal recommendationConfidence;
    /** HIGH/MEDIUM/LOW。 */
    private String confidenceLevel;
    /** STABLE/OBSERVING/RANK_JUMP/HORIZON_DIVERGED/NEGATIVE_EVIDENCE/EVIDENCE_MISSING。 */
    private String stabilityStatus;
    /** 包含当前交易日在内的连续历史观察日数。 */
    private Integer observationDays;
    private Integer previousRank;
    /** 正数表示较上一有效交易日上升。 */
    private Integer rankChange;
    private BigDecimal turnoverPenalty;
    /** 挑战者模型预测的未来20日行业相对收益百分比，不参与正式排序。 */
    private BigDecimal challengerPredictionPct;
    /** 基于样本外分箱校准的方向置信度百分比。 */
    private BigDecimal challengerConfidence;
    private String challengerDirection;
    private String challengerModelVersion;
    /** 固定为OBSERVING，禁止被前端解释为已启用策略。 */
    private String challengerStatus;
    private String challengerNote;
    /** 全量达标候选中的稳定排名，区别于行业分散后的页面展示排名。 */
    private Integer stabilityRank;
    private List<QuantCandidateHorizonScoreVO> horizonScores = new ArrayList<>();
    private List<String> invalidationReasons = new ArrayList<>();
    /** 旧绝对总分在当前同类候选横截面的百分位。 */
    private BigDecimal marketPercentile;
    /** 旧绝对总分在同行业候选中的百分位。 */
    private BigDecimal industryPercentile;
    /** 去极值、标准化并扣除行业均值后的市场百分位。 */
    private BigDecimal industryNeutralPercentile;
    /** AVAILABLE / LOCAL_SAMPLE / SMALL_SAMPLE / INDUSTRY_MISSING / TYPE_FALLBACK。 */
    private String crossSectionStatus;
    private String rankingNote;
    private Integer closeScore;
    private Integer scoreChange;
    private Boolean intraday;
    private Boolean delayedFlag;
    private Boolean fundamentalAvailable;
    private Integer trendScore;
    private Integer trendMaxScore;
    private Integer momentumScore;
    private Integer momentumMaxScore;
    private Integer volumeScore;
    private Integer volumeMaxScore;
    private Integer riskScore;
    private Integer riskMaxScore;
    private Integer stabilityScore;
    private Integer stabilityMaxScore;
    private Integer fundamentalScore;
    private Integer fundamentalMaxScore;
    private String candidateLevel;
    /** RESEARCH_READY / WATCH_WAIT / EVIDENCE_BLOCKED / RISK_BLOCKED / DATA_BLOCKED。 */
    private String recommendationActionStatus;
    /** 面向页面展示的推荐行动分层。 */
    private String recommendationActionLabel;
    /** 一句话解释为什么当前标的进入这个推荐分层。 */
    private String recommendationSummary;
    /** 最主要的正向贡献。 */
    private String primaryPositiveSignal;
    /** 当前最需要核对或等待的弱项。 */
    private String primaryWatchPoint;
    /** 市场、行业、个股三层解释，只做结构化展示，不新增评分。 */
    private String marketLayerConclusion;
    private String industryLayerConclusion;
    private String securityLayerConclusion;
    /** CONSENSUS_POSITIVE / CONSENSUS_CAUTION / DIVERGED / NEUTRAL / UNAVAILABLE。 */
    private String championChallengerRelation;
    private String championChallengerRelationLabel;
    private String championChallengerComparison;
    /** 页面提示的下一步处理清单，避免把高分误读为直接买入。 */
    private List<String> recommendationNextSteps = new ArrayList<>();
    /** 人工复核就绪度，仅用于决定先看哪只，不参与正式排序和交易。 */
    private Integer manualReviewReadinessScore;
    /** 人工复核就绪度标签。 */
    private String manualReviewReadinessLabel;
    private String riskLevel;
    /** 是否通过统一买入门禁；false 表示仅可观察，不可作为新增买入建议。 */
    private Boolean buyAllowed;
    /** 统一买入门禁或账户约束拒绝原因。 */
    private String buyBlockReason;
    private BigDecimal entryLow;
    private BigDecimal entryHigh;
    private BigDecimal stopLoss;
    private BigDecimal targetPrice;
    private String strongFlowSector;
    private BigDecimal sectorMainNetInflow;
    private String capitalFlowStatus;
    private List<String> reasons = new ArrayList<>();
    private List<String> risks = new ArrayList<>();
}


