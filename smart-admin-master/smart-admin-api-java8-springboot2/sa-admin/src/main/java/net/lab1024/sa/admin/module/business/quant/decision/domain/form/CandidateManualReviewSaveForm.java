package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class CandidateManualReviewSaveForm {

    @NotNull(message = "评分日不能为空")
    private LocalDate quoteDate;

    @NotBlank(message = "标的类型不能为空")
    @Length(max = 16, message = "标的类型过长")
    private String securityType;

    @NotNull(message = "标的不能为空")
    private Long securityId;

    @Length(max = 32, message = "证券代码过长")
    private String symbol;

    @Length(max = 80, message = "证券名称过长")
    private String securityName;

    @Length(max = 80, message = "行业名称过长")
    private String industryName;

    @NotBlank(message = "复核状态不能为空")
    @Length(max = 16, message = "复核状态过长")
    private String reviewStatus;

    @Length(max = 500, message = "复核备注最多500字")
    private String reviewNote;

    /** CORRECT / INCORRECT / MISSED / UNDETERMINED；空表示只更新复核进度。 */
    @Length(max = 32, message = "复盘结论过长")
    private String reviewOutcome;

    /** 统一错误原因码；只作为研究归因，不参与正式评分。 */
    private List<String> errorReasonCodes = new ArrayList<>();

    @Length(max = 32, message = "推荐行动状态过长")
    private String recommendationActionStatus;

    private Integer manualReviewReadinessScore;

    private Integer rank;

    private BigDecimal recommendationScore;

    private BigDecimal recommendationConfidence;

    @Length(max = 32, message = "置信等级过长")
    private String confidenceLevel;

    @Length(max = 64, message = "稳定状态过长")
    private String stabilityStatus;

    @Length(max = 300, message = "推荐摘要过长")
    private String recommendationSummary;
}
