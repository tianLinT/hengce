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
    private String underlyingCode;
    private String underlyingName;
    private BigDecimal conversionPrice;
    private LocalDate maturityDate;
    private String redemptionStatus;
    private String masterDataStatus;
    private String masterDataMessage;
    private LocalDateTime masterDataUpdateTime;
}