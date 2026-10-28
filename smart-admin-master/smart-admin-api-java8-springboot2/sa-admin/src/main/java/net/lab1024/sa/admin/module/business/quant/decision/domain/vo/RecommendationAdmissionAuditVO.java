package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 候选池准入条件在评分日的冻结证据。 */
@Data
public class RecommendationAdmissionAuditVO {
    private Boolean evidenceAvailable;
    private String evidenceSource;
    private Boolean newBuyEligible;
    private Boolean currentHolding;
    private LocalDate listingDate;
    private Integer listingCalendarDays;
    private Integer minimumListingCalendarDays;
    private Boolean listingAgePassed;
    private Boolean listedMasterPassed;
    private Boolean stDelistingNamePassed;
    private LocalDate latestQuoteDate;
    private Boolean latestQuotePassed;
    /** 候选扫描以评分日存在最新日K作为非停牌的保守证据。 */
    private String suspensionEvidence;
    private Integer recentKlineCount;
    private Integer minimumKlineCount;
    private Boolean historyLengthPassed;
    private BigDecimal averageAmount20;
    private BigDecimal minimumAverageAmount20;
    private Boolean liquidityPassed;
    private Boolean dataQualityPassed;
    private String dataQualityRule;
    private List<String> bypassReasons = new ArrayList<>();
    private String admissionNote;
}
