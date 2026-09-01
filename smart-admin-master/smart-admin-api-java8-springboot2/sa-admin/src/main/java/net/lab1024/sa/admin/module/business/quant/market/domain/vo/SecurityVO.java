package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;

@Data
public class SecurityVO {
    private Long securityId;
    private String symbol;
    private String code;
    private String securityName;
    private String securityType;
    private String market;
    private String region;
    private String industryCode;
    private String industryName;
    private String conceptNames;
    private String styleTag;
    private String industrySource;
    private LocalDateTime industryUpdateTime;
    private LocalDate listingDate;
    private String underlyingCode;
    private String underlyingName;
    private BigDecimal conversionPrice;
    private LocalDate maturityDate;
    private String redemptionStatus;
    private LocalDateTime redemptionStatusUpdateTime;
    private String redemptionDataStatus;
    private String redemptionStatusLabel;
    private String masterDataStatus;
    private String masterDataStatusLabel;
    private String masterDataMessage;
    private LocalDateTime masterDataUpdateTime;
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
