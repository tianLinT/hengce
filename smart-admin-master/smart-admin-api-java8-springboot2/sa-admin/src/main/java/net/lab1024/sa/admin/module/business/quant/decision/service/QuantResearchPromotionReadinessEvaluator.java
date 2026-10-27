package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPortfolioObservationVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPromotionReadinessVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;

/** Deterministic promotion gates for the frozen research champion. */
class QuantResearchPromotionReadinessEvaluator {

    private static final List<Integer> REQUIRED_HORIZONS = Arrays.asList(5, 10, 20);
    private static final BigDecimal MAX_TURNOVER_PCT = new BigDecimal("40.00");

    ResearchPromotionReadinessVO evaluate(Long forwardRunId, ResearchChampionForwardResultVO source) {
        ResearchPromotionReadinessVO result = new ResearchPromotionReadinessVO();
        result.setForwardRunId(forwardRunId);
        if (source == null) {
            result.setReadinessStatus("NO_EVIDENCE");
            result.setReadinessStatusLabel("暂无前向证据");
            result.setNote("先运行冻结研究冠军前向检查；没有证据时不能提交受限试用审核。");
            return result;
        }
        result.setBaselineValidationRunId(source.getBaselineValidationRunId());
        addGate(result, "MATURE_DAYS", "共同成熟交易日",
                value(source.getAvailableDateCount()) >= 60,
                value(source.getAvailableDateCount()) + "日", "至少60日",
                "T+5/T+10/T+20必须在同一批评分日上全部成熟");
        addGate(result, "CHECKPOINT_STATUS", "60日检查点状态",
                "CHECKPOINT_60_REVIEW".equals(source.getCheckpointStatus()),
                text(source.getCheckpointStatusLabel()), "60日待人工审核",
                "较早检查点或前向偏弱状态均不能批准");
        addGate(result, "ALL_HORIZONS", "挑战者三周期指标",
                Boolean.TRUE.equals(source.getAllHorizonsQualified()),
                Boolean.TRUE.equals(source.getAllHorizonsQualified()) ? "全部通过" : "存在未通过",
                "T+5/T+10/T+20全部通过", "沿用冻结参数和预注册成本门槛");

        ResearchPortfolioObservationVO portfolio = source.getPortfolioObservation();
        addPortfolioGates(result, source, portfolio);
        boolean passed = result.getGates().stream().allMatch(item -> Boolean.TRUE.equals(item.getPassed()));
        result.setEligibleForReview(passed);
        if (passed) {
            result.setReadinessStatus("READY_FOR_MANUAL_REVIEW");
            result.setReadinessStatusLabel("可提交人工审核");
            result.setNote("全部冻结前向门禁通过。人工批准只允许进入受限模拟/灰度准备，不会自动修改生产评分、启用策略或创建订单。");
        } else if (value(source.getAvailableDateCount()) < 60) {
            result.setReadinessStatus("WAITING_DATA");
            result.setReadinessStatusLabel("等待60日证据");
            result.setNote("前向证据尚未达到60个共同成熟交易日，继续保持研究隔离。");
        } else {
            result.setReadinessStatus("BLOCKED");
            result.setReadinessStatusLabel("门禁未通过");
            result.setNote("60日证据已形成但存在失败门禁，不允许批准受限试用；不得通过降低门槛绕过失败结果。");
        }
        return result;
    }

    private void addPortfolioGates(ResearchPromotionReadinessVO result,
            ResearchChampionForwardResultVO source, ResearchPortfolioObservationVO portfolio) {
        addGate(result, "PORTFOLIO_AVAILABLE", "研究组合证据",
                portfolio != null, portfolio == null ? "缺失" : "已生成", "必须存在",
                "组合证据与正式候选、订单和账户资金隔离");
        if (portfolio == null) return;
        int requiredSelections = 60 * Math.max(1, value(source.getTopKCount()));
        addGate(result, "MATURE_SELECTIONS", "完整成熟入选记录",
                value(portfolio.getFullyMatureSelectionCount()) >= requiredSelections,
                value(portfolio.getFullyMatureSelectionCount()) + "条", "至少" + requiredSelections + "条",
                "按60个日期与冻结Top-N计算");
        List<ResearchPortfolioObservationVO.HorizonSummaryVO> horizons = portfolio.getHorizons() == null
                ? java.util.Collections.emptyList() : portfolio.getHorizons();
        for (Integer horizon : REQUIRED_HORIZONS) {
            ResearchPortfolioObservationVO.HorizonSummaryVO item = horizons.stream()
                    .filter(value -> horizon.equals(value.getHoldingDays())).findFirst().orElse(null);
            boolean mature = item != null && value(item.getMatureDateCount()) >= 60;
            boolean grossPositive = item != null && positive(item.getAverageGrossReturnPct());
            boolean relativePositive = item != null && positive(item.getAverageRelativeReturnPct());
            addGate(result, "PORTFOLIO_T" + horizon, "研究组合T+" + horizon,
                    mature && grossPositive && relativePositive,
                    item == null ? "缺失" : value(item.getMatureDateCount()) + "日，原始"
                            + pct(item.getAverageGrossReturnPct()) + "，相对" + pct(item.getAverageRelativeReturnPct()),
                    "60日且原始/相对收益均为正", "不以单一短周期替代三周期一致性");
        }
        addGate(result, "TURNOVER", "平均换手",
                portfolio.getAverageTurnoverPct() != null
                        && portfolio.getAverageTurnoverPct().compareTo(MAX_TURNOVER_PCT) <= 0,
                pct(portfolio.getAverageTurnoverPct()), "不高于40.00%", "控制组合可执行性和交易成本风险");
        BigDecimal concentrationLimit = BigDecimal.valueOf(Math.max(1, value(source.getTopKIndustryCap())))
                .multiply(new BigDecimal("100"))
                .divide(BigDecimal.valueOf(Math.max(1, value(source.getTopKCount()))), 2, RoundingMode.HALF_UP);
        addGate(result, "INDUSTRY_CONCENTRATION", "最高行业集中度",
                portfolio.getMaximumIndustryConcentrationPct() != null
                        && portfolio.getMaximumIndustryConcentrationPct().compareTo(concentrationLimit) <= 0,
                pct(portfolio.getMaximumIndustryConcentrationPct()), "不高于" + pct(concentrationLimit),
                "按冻结Top-N和行业上限动态计算");
    }

    private void addGate(ResearchPromotionReadinessVO result, String code, String label,
            boolean passed, String actual, String required, String note) {
        ResearchPromotionReadinessVO.GateVO gate = new ResearchPromotionReadinessVO.GateVO();
        gate.setGateCode(code);
        gate.setGateLabel(label);
        gate.setPassed(passed);
        gate.setActualValue(actual);
        gate.setRequiredValue(required);
        gate.setNote(note);
        result.getGates().add(gate);
    }

    private boolean positive(BigDecimal value) { return value != null && value.compareTo(BigDecimal.ZERO) > 0; }
    private int value(Integer value) { return value == null ? 0 : value; }
    private String text(String value) { return value == null || value.trim().isEmpty() ? "缺失" : value; }
    private String pct(BigDecimal value) {
        return value == null ? "--" : value.setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
    }
}
