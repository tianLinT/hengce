package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 推荐从模型原始动作到最终可执行动作的统一处置证据。
 */
@Data
public class RecommendationDispositionAuditVO {
    private Boolean evidenceAvailable;
    private String modelAction;
    private String finalAction;
    private Boolean actionChanged;
    private Boolean buyAllowed;
    private String riskGateStatus;
    private List<String> riskGateReasons = new ArrayList<>();
    /** 禁止进入新买入结果集的硬原因。 */
    private List<String> exclusionReasons = new ArrayList<>();
    /** 原始动作被改为观察、持有等较保守动作的原因。 */
    private List<String> degradationReasons = new ArrayList<>();
    private String tradeSide;
    private LocalDate recommendationValidThrough;
    private String validityRule;
}
