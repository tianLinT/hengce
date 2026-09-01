package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 某一观察区间的行业或全市场等权收益。 */
@Data
public class QuantForwardBenchmarkDTO {
    private Integer sampleCount;
    private BigDecimal returnPct;
}
