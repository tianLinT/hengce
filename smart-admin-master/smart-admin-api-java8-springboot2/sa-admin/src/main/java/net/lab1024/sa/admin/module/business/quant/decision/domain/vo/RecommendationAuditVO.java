package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 单次推荐计算的结构化审计证据。
 */
@Data
public class RecommendationAuditVO {
    private Long snapshotId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private LocalDate scoreDate;
    private LocalDate dataCutoffDate;
    private LocalDateTime analyzedTime;
    private Long strategyVersionId;
    private String strategyVersionName;
    /** 策略版本与因子配置指纹组合，用于判断两次评分口径是否一致。 */
    private String factorVersion;
    private String factorConfigFingerprint;
    private Integer totalScore;
    private String action;
    private BigDecimal currentPrice;
    private LocalDate financialReportDate;
    private LocalDate financialDisclosureDate;
    private String adjustType;
    private String snapshotSource;
    private String industryNameAtScore;
    private String industrySourceAtScore;
    /** HISTORY / CURRENT_FALLBACK / MISSING。 */
    private String industryEvidenceStatus;
    /** 最近最多120个交易日内实际存在的日K数量。 */
    private Integer klineActualCount;
    private Integer klineExpectedCount;
    private BigDecimal klineCompletenessPct;
    /** 个股日线决策仅对当前评分交易日有效；出现新收盘K线后需重新计算。 */
    private LocalDate recommendationValidThrough;
    private List<FactorScoreVO> factors = new ArrayList<>();
    /** 固定六类、字段口径一致的因子贡献列表，供后台展示和跨入口对比。 */
    private List<RecommendationFactorAuditVO> factorContributions = new ArrayList<>();
    private List<QuantFactorPercentileVO> factorPercentiles = new ArrayList<>();
    private Map<String, Object> metrics = new LinkedHashMap<>();
    private Map<String, Object> factorConfig = new LinkedHashMap<>();
    private Map<String, Object> riskGate = new LinkedHashMap<>();
    /** 模型动作、风险门禁、硬排除、降级和有效期的统一处置链。 */
    private RecommendationDispositionAuditVO dispositionAudit;
    /** 同日期、同策略候选快照中固化的横截面排名和行业分散证据。 */
    private RecommendationRankingAuditVO rankingAudit;
    /** 上市、状态、行情新鲜度、流动性和数据质量的候选池准入证据。 */
    private RecommendationAdmissionAuditVO admissionAudit;
    /** 正式候选池与个股决策的同日、同版本、同配置评分一致性。 */
    private RecommendationScoringConsistencyAuditVO scoringConsistencyAudit;
    /** 所有关键证据存在且未发现未来数据时为 true。 */
    private Boolean auditComplete;
    /** 缺失、解析失败或日期越界等可复核问题。 */
    private List<String> auditWarnings = new ArrayList<>();
}
