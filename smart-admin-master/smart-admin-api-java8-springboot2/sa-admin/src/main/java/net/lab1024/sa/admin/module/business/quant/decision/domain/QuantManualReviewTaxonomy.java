package net.lab1024.sa.admin.module.business.quant.decision.domain;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Candidate-review outcomes and attribution reasons shared by storage and UI contracts. */
public final class QuantManualReviewTaxonomy {

    public static final String CORRECT = "CORRECT";
    public static final String INCORRECT = "INCORRECT";
    public static final String MISSED = "MISSED";
    public static final String UNDETERMINED = "UNDETERMINED";

    public static final String DATA_QUALITY = "DATA_QUALITY";
    public static final String TREND_MISJUDGMENT = "TREND_MISJUDGMENT";
    public static final String PRICE_VOLUME_MISJUDGMENT = "PRICE_VOLUME_MISJUDGMENT";
    public static final String INDUSTRY_CONCENTRATION = "INDUSTRY_CONCENTRATION";
    public static final String EVENT_SHOCK = "EVENT_SHOCK";
    public static final String GATE_INSUFFICIENT = "GATE_INSUFFICIENT";

    public static final List<String> OUTCOMES = Collections.unmodifiableList(Arrays.asList(
            CORRECT, INCORRECT, MISSED, UNDETERMINED));

    public static final Map<String, String> OUTCOME_LABELS;
    public static final Map<String, String> REASON_LABELS;

    static {
        Map<String, String> outcomes = new LinkedHashMap<>();
        outcomes.put(CORRECT, "正确推荐");
        outcomes.put(INCORRECT, "错误推荐");
        outcomes.put(MISSED, "漏选");
        outcomes.put(UNDETERMINED, "不可判断");
        OUTCOME_LABELS = Collections.unmodifiableMap(outcomes);

        Map<String, String> reasons = new LinkedHashMap<>();
        reasons.put(DATA_QUALITY, "数据问题");
        reasons.put(TREND_MISJUDGMENT, "趋势误判");
        reasons.put(PRICE_VOLUME_MISJUDGMENT, "量价误判");
        reasons.put(INDUSTRY_CONCENTRATION, "行业集中");
        reasons.put(EVENT_SHOCK, "事件冲击");
        reasons.put(GATE_INSUFFICIENT, "门禁不足");
        REASON_LABELS = Collections.unmodifiableMap(reasons);
    }

    private QuantManualReviewTaxonomy() {
    }
}
