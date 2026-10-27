package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.time.LocalDate;

/**
 * 标的日K本地落库汇总。
 */
@Data
public class QuantDailyQuoteSummaryDTO {

    private Long securityId;

    private Integer actualCount;

    private LocalDate earliestDate;

    private LocalDate latestDate;
}
