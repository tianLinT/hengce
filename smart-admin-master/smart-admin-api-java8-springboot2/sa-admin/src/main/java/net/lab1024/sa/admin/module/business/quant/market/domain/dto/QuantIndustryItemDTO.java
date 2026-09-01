package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;

/** 免费行业数据源返回的单只股票行业归属。 */
@Data
public class QuantIndustryItemDTO {
    private String symbol;
    private String code;
    private String name;
    private String industryCode;
    private String industryName;
    private String classification;
    private LocalDate sourceUpdateDate;
}
