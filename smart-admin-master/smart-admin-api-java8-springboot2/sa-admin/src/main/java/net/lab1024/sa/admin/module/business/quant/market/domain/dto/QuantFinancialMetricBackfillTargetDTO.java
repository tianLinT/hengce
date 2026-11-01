package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;

/** 已有正式披露日、但指定报告期仍缺少可用指标的增量目标。 */
@Data
public class QuantFinancialMetricBackfillTargetDTO {
    private Long securityId;
    private String symbol;
    private String code;
    private String securityName;
    private String industryName;
    private LocalDate disclosureDate;
}
