package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class QuantFinancialDisclosureBatchDTO {
    private String provider;
    private String source;
    private LocalDate reportDate;
    private Integer itemCount;
    private List<String> warnings = new ArrayList<>();
    private List<DisclosureItem> items = new ArrayList<>();

    @Data
    public static class DisclosureItem {
        private String code;
        private String name;
        private LocalDate reportDate;
        private LocalDate disclosureDate;
    }
}
