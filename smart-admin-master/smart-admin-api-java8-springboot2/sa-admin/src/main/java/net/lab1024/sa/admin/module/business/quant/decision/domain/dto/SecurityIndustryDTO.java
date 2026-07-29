package net.lab1024.sa.admin.module.business.quant.decision.domain.dto;

import lombok.Data;

/** 标的最新行业归属查询结果。 */
@Data
public class SecurityIndustryDTO {
    /** 标的主键。 */
    private Long securityId;
    /** 行业名称。 */
    private String industryName;
}
