package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

@Data
public class ResearchPromotionReviewForm {
    /** APPROVE_LIMITED_TRIAL, DEFER, REJECT. */
    @NotBlank(message = "审核决定不能为空")
    private String decision;

    @NotBlank(message = "审核意见不能为空")
    @Size(min = 10, max = 500, message = "审核意见需要10至500个字符")
    private String reviewComment;
}
