package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 推荐生成时固化的横截面排名与行业分散证据。
 */
@Data
public class RecommendationRankingAuditVO {
    private Boolean evidenceAvailable;
    private String evidenceSource;
    private Boolean fullMarketComparable;
    /** 全量达标候选中的稳定排名。 */
    private Integer marketRank;
    private Integer qualifiedCandidateCount;
    private Integer industryRank;
    private Integer industryCandidateCount;
    private BigDecimal marketPercentile;
    private BigDecimal industryPercentile;
    private BigDecimal industryNeutralPercentile;
    /** AVAILABLE / LOCAL_SAMPLE / SMALL_SAMPLE / INDUSTRY_MISSING / TYPE_FALLBACK。 */
    private String crossSectionStatus;
    private String rankingNote;
    private Boolean selectedAfterDiversification;
    /** 行业分散后的页面展示排名；未入选时为空。 */
    private Integer diversifiedDisplayRank;
    private Integer selectedCandidateCount;
    private Integer selectedIndustryCount;
    private Integer industrySelectedCount;
    private Integer industryDiversifyCap;
    private String diversificationNote;
}
