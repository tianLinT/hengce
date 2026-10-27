package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** Manual, research-only decision for a frozen champion forward checkpoint. */
@Data
@TableName("t_quant_research_promotion_review")
public class QuantResearchPromotionReviewEntity {
    @TableId(type = IdType.AUTO)
    private Long reviewId;
    private Long employeeId;
    private Long baselineValidationRunId;
    private Long forwardRunId;
    private String decision;
    private String reviewComment;
    private String readinessStatus;
    private String evidenceSnapshotJson;
    private Boolean productionChangeApplied;
    private LocalDateTime createTime;
}
