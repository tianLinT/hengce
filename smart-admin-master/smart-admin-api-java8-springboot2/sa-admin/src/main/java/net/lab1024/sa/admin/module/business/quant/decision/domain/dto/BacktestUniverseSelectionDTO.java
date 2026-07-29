package net.lab1024.sa.admin.module.business.quant.decision.domain.dto;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;

import java.util.ArrayList;
import java.util.List;

/** 批量回测标的范围和分层抽样结果。 */
@Data
public class BacktestUniverseSelectionDTO {
    /** 最终参与回测的标的。 */
    private List<QuantSecurityEntity> securities = new ArrayList<>();
    /** 行业范围内满足数据要求的标的总数。 */
    private Integer eligibleCount;
    /** 行业范围内因质量不完整或日K不足被排除的标的数。 */
    private Integer dataExcludedCount;
    /** 本次行业筛选的文字说明。 */
    private String industryScope;
    /** 本次标的选择方法及可复现性说明。 */
    private String selectionNote;
}
