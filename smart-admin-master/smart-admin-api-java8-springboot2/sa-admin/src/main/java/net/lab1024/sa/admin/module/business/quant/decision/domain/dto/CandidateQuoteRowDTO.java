package net.lab1024.sa.admin.module.business.quant.decision.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class CandidateQuoteRowDTO {
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private String market;
    private String industryName;
    private LocalDate listingDate;
    private LocalDate tradeDate;
    private BigDecimal openPrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private BigDecimal closePrice;
    private BigDecimal prevClose;
    private Long volume;
    private BigDecimal amount;
}


