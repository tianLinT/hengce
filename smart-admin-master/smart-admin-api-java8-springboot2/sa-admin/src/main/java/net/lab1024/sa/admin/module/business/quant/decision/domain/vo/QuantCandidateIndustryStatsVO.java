package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 候选池行业分布摘要。
 */
@Data
public class QuantCandidateIndustryStatsVO {

    /** 行业名称。 */
    private String industryName;

    /** 达到候选条件的行业内标的数量。 */
    private Integer qualifiedCount;

    /** 本次最终展示入选的行业内标的数量。 */
    private Integer selectedCount;

    /** 行业内候选最高分。 */
    private Integer highestScore;

    /** 行业内候选平均分。 */
    private BigDecimal averageScore;

    /** 该行业候选占全部达标候选的比例。 */
    private BigDecimal concentrationPct;

    /** 行业内最高分标的名称。 */
    private String topSecurityName;

    /** 行业内最高分标的代码。 */
    private String topSymbol;

    /** 最终展示入选的行业内代表标的，最多保留少量名称用于页面提示。 */
    private List<String> selectedSecurityNames = new ArrayList<>();
}
