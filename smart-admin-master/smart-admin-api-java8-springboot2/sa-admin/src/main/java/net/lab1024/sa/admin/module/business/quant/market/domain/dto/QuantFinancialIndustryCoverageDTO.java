package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

/** 数据库聚合出的单行业财务覆盖统计。 */
@Data
public class QuantFinancialIndustryCoverageDTO {

    private String industryName;
    private Integer listedStockCount;
    private Integer usableStockCount;
}
