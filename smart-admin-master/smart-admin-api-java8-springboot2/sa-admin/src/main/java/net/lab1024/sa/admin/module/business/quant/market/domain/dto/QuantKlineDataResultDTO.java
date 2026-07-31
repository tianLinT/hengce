package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/** 统一行情源返回的日K数据及实际来源。 */
@Data
@AllArgsConstructor
public class QuantKlineDataResultDTO {

    /** 规范化后的日K列表。 */
    private List<TickFlowKlineDTO> items;

    /** 实际成功的数据源，例如AKShare新浪A股日K或TickFlow。 */
    private String dataSource;
}
