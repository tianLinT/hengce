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
    private Integer closeScore;
    private Integer scoreChange;
    private Boolean intraday;
    private Boolean delayedFlag;
    private Boolean fundamentalAvailable;
    private Integer trendScore;
    private Integer momentumScore;
    private Integer volumeScore;
    private Integer riskScore;
    private Integer stabilityScore;
    private Integer fundamentalScore;
    private String candidateLevel;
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


