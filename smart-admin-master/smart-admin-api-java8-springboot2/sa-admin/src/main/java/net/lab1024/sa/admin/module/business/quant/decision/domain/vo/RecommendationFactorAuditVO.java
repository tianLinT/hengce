package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 推荐审计中的统一因子贡献。固定按趋势、动量、量价、风险、稳定性和基本面输出。
 */
@Data
public class RecommendationFactorAuditVO {
    private String factorCode;
    private String factorName;
    /** 因子展示所使用的原始指标值，具体含义见 description。 */
    private BigDecimal rawValue;
    /** 当前使用同类市场横截面百分位作为标准化值，范围0-100。 */
    private BigDecimal standardizedValue;
    private String standardizationMethod;
    /** 不受生产权重影响的因子原始分。 */
    private Integer rawScore;
    private Integer rawMaxScore;
    /** 应用当前有效权重后的实际得分。 */
    private Integer score;
    /** 本次计算中该因子的实际满分；不可用因子为0。 */
    private Integer actualMaxScore;
    /** 总分为100时与实际满分一致，单独返回便于页面明确表达权重。 */
    private BigDecimal effectiveWeightPct;
    private String status;
    private String description;
    private Boolean evidenceAvailable;
}
