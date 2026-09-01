package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class TickFlowInstrumentDTO {
    private String symbol;
    private String code;
    private String name;
    private String type;
    private String exchange;
    private String region;
    private LocalDate listingDate;
    private Boolean listedFlag;
    private String industryCode;
    private String industryName;
    private String industrySource;
    private String industryClassification;
    private String underlyingCode;
    private String underlyingName;
    private BigDecimal conversionPrice;
    private LocalDate maturityDate;
    private String redemptionStatus;
    private Boolean redemptionStatusUpdated;
    private LocalDateTime redemptionStatusUpdateTime;
    private String masterDataStatus;
    private String masterDataMessage;
    private LocalDateTime masterDataUpdateTime;
}
