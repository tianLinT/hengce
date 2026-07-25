package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class TickFlowInstrumentDTO {
    private String symbol;
    private String code;
    private String name;
    private String type;
    private String exchange;
    private String region;
    private LocalDate listingDate;
}
