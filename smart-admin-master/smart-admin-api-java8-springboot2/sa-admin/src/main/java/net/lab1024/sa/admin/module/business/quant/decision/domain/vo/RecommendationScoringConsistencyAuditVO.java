package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 正式候选快照与个股决策快照的同日同版本评分一致性证据。 */
@Data
public class RecommendationScoringConsistencyAuditVO {
    private Boolean evidenceAvailable;
    private String candidateSnapshotSource;
    private Boolean scoreDateMatched;
    private Boolean strategyVersionMatched;
    private Boolean factorConfigMatched;
    private Boolean totalScoreMatched;
    private Boolean factorScoresMatched;
    private Boolean consistent;
    private List<String> mismatchReasons = new ArrayList<>();
}
