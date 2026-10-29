package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class CandidateManualReviewVO {

    private Long reviewId;

    private Long securityId;

    private String symbol;

    private String securityName;

    private String industryName;

    private String securityType;

    private LocalDate quoteDate;

    private String reviewStatus;

    private String reviewStatusLabel;

    private String reviewNote;

    private String reviewOutcome;

    private String reviewOutcomeLabel;

    private List<String> errorReasonCodes = new ArrayList<>();

    private List<String> errorReasonLabels = new ArrayList<>();

    private String recommendationActionStatus;

    private Integer manualReviewReadinessScore;

    private LocalDateTime updateTime;
}
