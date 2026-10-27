package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class CandidatePoolVO {
    private String mode;
    private LocalDate quoteDate;
    private LocalDateTime realtimeQuoteTime;
    private LocalDateTime generatedTime;
    private Integer totalUniverseCount;
    private Integer localDataSecurityCount;
    private BigDecimal coveragePct;
    private Boolean fullMarketComparable;
    private Integer dataQualityExcludedCount;
    private Integer scannedCount;
    private Integer qualifiedCount;
    private Integer insufficientHistoryCount;
    private Integer staleQuoteCount;
    private Integer excludedNameCount;
    /** 上市不足60个自然日、未进入正式推荐的新股数量。 */
    private Integer newStockExcludedCount;
    private Integer lowLiquidityCount;
    private Integer insufficientMetricCount;
    private Integer belowScoreCount;
    private Integer highestScore;
    private Integer closeQualifiedCount;
    private Integer realtimeRequestedCount;
    private Integer realtimeAvailableCount;
    private Integer realtimeDelayedCount;
    private Boolean intradayAvailable;
    private Boolean fundFlowAvailable;
    private String scanScope;
    private String dataNote;
    /** 是否启用行业分散展示。 */
    private Boolean industryDiversified;
    /** 同一行业优先入选软上限；0 表示不限制。 */
    private Integer industryDiversifyCap;
    /** 本次最终展示覆盖的行业数量。 */
    private Integer selectedIndustryCount;
    /** 达标候选的行业分布摘要。 */
    private List<QuantCandidateIndustryStatsVO> industryStats = new ArrayList<>();
    private String rankingMethodVersion;
    private Boolean rankingHistoryAvailable;
    private Long strategyVersionId;
    /** AVAILABLE/UNQUALIFIED/MISSING/INCOMPATIBLE/INVALID/ERROR/SIMULATION。 */
    private String multiHorizonEvidenceStatus;
    private String multiHorizonEvidenceMethodVersion;
    private String multiHorizonEvidenceNote;
    private List<QuantCandidateHorizonEvidenceVO> horizonEvidences = new ArrayList<>();
    private List<QuantCandidateGroupStabilityVO> groupStabilities = new ArrayList<>();
    /** 是否加载到可用的旁路挑战者模型。 */
    private Boolean challengerModelAvailable;
    private Boolean challengerModelStorageAvailable;
    private String challengerModelVersion;
    private String challengerModelStatus;
    private Integer challengerPredictedCount;
    private String challengerModelNote;
    /** 候选池本次扫描是否允许被解释为新增买入候选。 */
    private Boolean buyAllowed;
    /** 统一门禁关闭或账户风控阻断原因。 */
    private String buyBlockReason;
    /** 可直接进入重点研究的候选数量。 */
    private Integer researchReadyCount;
    /** 需要继续观察但仍值得跟进的候选数量。 */
    private Integer watchWaitCount;
    /** 因前向证据或验证门槛不足而阻断的候选数量。 */
    private Integer evidenceBlockedCount;
    /** 因买入门禁或风险约束阻断的候选数量。 */
    private Integer riskBlockedCount;
    /** 因数据口径降级或横截面不可比而阻断的候选数量。 */
    private Integer dataBlockedCount;
    /** 可跟进候选数量，等于重点研究加观察等待。 */
    private Integer actionableCount;
    /** 本次候选池的推荐行动摘要。 */
    private String recommendationActionNote;
    /** 本批候选最常见的观察点，格式为“原因 · 数量”。 */
    private List<String> topWatchPoints = new ArrayList<>();
    private List<String> diagnostics = new ArrayList<>();
    private List<QuantCandidateVO> candidates = new ArrayList<>();
}

