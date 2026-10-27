package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;

import javax.validation.Valid;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import java.time.LocalDate;

/** 保存K线形态人工复核留痕。 */
@Data
public class QuantPatternManualReviewSaveForm {

    @NotNull(message = "标的不能为空")
    private Long securityId;

    @NotBlank(message = "证券代码不能为空")
    private String symbol;

    @NotBlank(message = "证券名称不能为空")
    private String securityName;

    private String securityType;

    @Pattern(regexp = "^(forward|forward_additive|none)$", message = "复权方式不正确")
    private String adjustType = "forward";

    @Pattern(regexp = "^(day|week|month)$", message = "形态留痕仅支持日线、周线和月线")
    private String period = "day";

    /** 研判使用的最后一根K线日期。为空时使用分析结果的 latestTradeDate。 */
    private LocalDate analysisDate;

    /** TRACK / WATCH / SKIP，用于后续复盘分组；默认跟踪。 */
    @Pattern(regexp = "^(TRACK|WATCH|SKIP)$", message = "复核动作不正确")
    private String reviewAction = "TRACK";

    private String reviewNote;

    @Valid
    @NotNull(message = "研判结果不能为空")
    private QuantPatternAnalysisVO analysis;
}
