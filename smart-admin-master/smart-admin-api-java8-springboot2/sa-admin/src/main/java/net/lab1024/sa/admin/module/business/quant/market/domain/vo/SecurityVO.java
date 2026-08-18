package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class SecurityVO {
    private Long securityId;
    private String symbol;
    private String code;
    private String securityName;
    private String securityType;
    private String market;
    private String region;
    private LocalDate listingDate;
    private Boolean listedFlag;
    private String qualityStatus;
    private String qualityStatusLabel;
    private Integer actualKlineCount;
    private Integer expectedKlineCount;
    private LocalDate earliestKlineDate;
    private LocalDate latestKlineDate;
    private LocalDate expectedLatestKlineDate;
    private Integer missingCount;
    private Integer duplicateCount;
    private Integer abnormalPriceCount;
    private Integer abnormalVolumeCount;
    private Integer maxContinuousGap;
    private String calendarSource;
    private String qualityProblemReason;
    private LocalDateTime qualityCheckTime;
    private LocalDateTime updateTime;
}
