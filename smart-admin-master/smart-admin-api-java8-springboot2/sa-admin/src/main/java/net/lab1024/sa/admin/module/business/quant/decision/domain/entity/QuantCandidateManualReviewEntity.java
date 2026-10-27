package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 正式候选池人工复核台账。
 *
 * <p>该表只保存人工研究过程，不改变正式推荐分、候选排序、买入门禁或策略启用状态。</p>
 */
@Data
@TableName("t_quant_candidate_manual_review")
public class QuantCandidateManualReviewEntity {

    @TableId(type = IdType.AUTO)
    private Long reviewId;

    private Long employeeId;

    private String securityType;

    private LocalDate quoteDate;

    private Long securityId;

    private String symbol;

    private String securityName;

    private String industryName;

    /** REVIEWED / WATCH / SKIP。 */
    private String reviewStatus;

    private String reviewNote;

    private String recommendationActionStatus;

    private Integer manualReviewReadinessScore;

    private String snapshotJson;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
