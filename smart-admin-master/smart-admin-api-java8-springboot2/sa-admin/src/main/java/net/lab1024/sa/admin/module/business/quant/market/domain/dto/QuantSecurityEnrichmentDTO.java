package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 巨潮资讯返回的单标的官方资料和统一行业历史。 */
@Data
public class QuantSecurityEnrichmentDTO {
    private String provider;
    private String source;
    private String symbol;
    private String code;
    private String name;
    private LocalDate listingDate;
    private String industryCode;
    private String industryName;
    private String classification;
    private LocalDate sourceUpdateDate;
    private List<IndustryHistoryItem> historyItems = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();

    @Data
    public static class IndustryHistoryItem {
        private LocalDate effectiveStartDate;
        private String industryCode;
        private String industryName;
        private String classification;
    }
}
