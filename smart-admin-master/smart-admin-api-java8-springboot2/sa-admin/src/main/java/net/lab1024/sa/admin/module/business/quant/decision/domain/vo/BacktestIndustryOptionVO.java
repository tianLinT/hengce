package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 批量回测可选的东方财富行业板块。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BacktestIndustryOptionVO {
    /** 东方财富行业板块代码。 */
    private String sectorCode;
    /** 行业板块名称。 */
    private String sectorName;
}
