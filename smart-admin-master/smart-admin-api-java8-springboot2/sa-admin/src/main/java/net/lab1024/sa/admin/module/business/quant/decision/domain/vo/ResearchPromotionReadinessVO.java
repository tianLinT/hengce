package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Human-review gate for a frozen research champion; never applies production changes. */
@Data
public class ResearchPromotionReadinessVO {
    private String protocolVersion = "FROZEN_PROMOTION_REVIEW_V1";
    private Long baselineValidationRunId;
    private Long forwardRunId;
    private Long strategyVersionId;
    private String readinessStatus;
    private String readinessStatusLabel;
    /** WAITING_FORWARD / FORWARD_OBSERVING / PENDING_REVIEW / FORWARD_BLOCKED / REJECTED / LIMITED_TRIAL_APPROVED / EVIDENCE_INVALID。 */
    private String governanceStage;
    private String governanceStageLabel;
    private Boolean eligibleForReview = false;
    private LocalDate evidenceObservationEndDate;
    private LocalDate latestMarketDate;
    private Integer evidenceLagTradingDays;
    private Boolean evidenceFresh;
    private Boolean storageAvailable = true;
    private Boolean researchOnly = true;
    private Boolean productionChangeApplied = false;
    private Boolean ordersCreated = false;
    private String note;
    private List<GateVO> gates = new ArrayList<>();
    private ReviewVO latestReview;
    private List<ReviewVO> reviewHistory = new ArrayList<>();

    @Data
    public static class GateVO {
        private String gateCode;
        private String gateLabel;
        private Boolean passed;
        private String actualValue;
        private String requiredValue;
        private String note;
    }

    @Data
    public static class ReviewVO {
        private Long reviewId;
        private Long forwardRunId;
        private String decision;
        private String decisionLabel;
        private String reviewComment;
        private String readinessStatus;
        private Boolean productionChangeApplied;
        private LocalDateTime createTime;
    }
}
