package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.AllArgsConstructor;
import lombok.Getter;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestWindowVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Time-boundary generation and robustness evaluation for rolling portfolio backtests. */
public class QuantRollingBacktestEngine {

    public List<WindowRange> buildWindows(LocalDate start, LocalDate end, int trainingMonths,
                                          int validationMonths, int stepMonths, int maxWindows) {
        List<WindowRange> allWindows = new ArrayList<>();
        if (start == null || end == null || start.isAfter(end) || stepMonths < validationMonths || maxWindows < 1) return allWindows;
        LocalDate trainingStart = start;
        while (true) {
            LocalDate trainingEnd = trainingStart.plusMonths(trainingMonths).minusDays(1);
            LocalDate validationStart = trainingEnd.plusDays(1);
            LocalDate validationEnd = validationStart.plusMonths(validationMonths).minusDays(1);
            if (validationEnd.isAfter(end)) break;
            allWindows.add(new WindowRange(allWindows.size() + 1, trainingStart, trainingEnd, validationStart, validationEnd));
            trainingStart = trainingStart.plusMonths(stepMonths);
        }
        int first = Math.max(0, allWindows.size() - maxWindows);
        List<WindowRange> result = new ArrayList<>();
        for (int i = first; i < allWindows.size(); i++) {
            WindowRange window = allWindows.get(i);
            result.add(new WindowRange(result.size() + 1, window.trainingStart, window.trainingEnd,
                    window.validationStart, window.validationEnd));
        }
        return result;
    }

    public RollingBacktestWindowVO evaluateWindow(WindowRange range, PortfolioBacktestResultVO training,
                                                   PortfolioBacktestResultVO validation) {
        RollingBacktestWindowVO result = new RollingBacktestWindowVO();
        result.setSequenceNo(range.sequenceNo); result.setTrainingStartDate(range.trainingStart);
        result.setTrainingEndDate(range.trainingEnd); result.setValidationStartDate(range.validationStart);
        result.setValidationEndDate(range.validationEnd); result.setTrainingReturnPct(training.getTotalReturnPct());
        result.setValidationReturnPct(validation.getTotalReturnPct()); result.setBenchmarkReturnPct(validation.getBenchmarkReturnPct());
        result.setExcessReturnPct(validation.getExcessReturnPct()); result.setMaxDrawdownPct(validation.getMaxDrawdownPct());
        result.setSharpeRatio(validation.getSharpeRatio()); result.setTradeCount(validation.getTradeCount());
        String regime = marketRegime(validation);
        result.setMarketRegime(regime); result.setMarketRegimeLabel(regimeLabel(regime));
        if (!"AVAILABLE".equals(validation.getBenchmarkStatus())) result.getQualificationNotes().add("真实市场基准缺失");
        if (validation.getTotalReturnPct() == null || validation.getTotalReturnPct().signum() <= 0) result.getQualificationNotes().add("验证区组合收益未大于0");
        if (validation.getExcessReturnPct() == null || validation.getExcessReturnPct().signum() <= 0) result.getQualificationNotes().add("验证区超额收益未大于0");
        if (validation.getMaxDrawdownPct() != null && validation.getMaxDrawdownPct().abs().compareTo(new BigDecimal("15")) > 0) result.getQualificationNotes().add("验证区最大回撤超过15%");
        if (validation.getSharpeRatio() == null || validation.getSharpeRatio().signum() <= 0) result.getQualificationNotes().add("验证区夏普比率未大于0");
        if (validation.getTradeCount() == null || validation.getTradeCount() == 0) result.getQualificationNotes().add("验证区没有已成交卖出记录");
        result.setQualified(result.getQualificationNotes().isEmpty());
        if (Boolean.TRUE.equals(result.getQualified())) result.getQualificationNotes().add("该窗口达到滚动验证参考线");
        return result;
    }

    public void summarize(RollingBacktestResultVO result) {
        int count = result.getWindows().size();
        int qualified = 0;
        BigDecimal returnSum = BigDecimal.ZERO, excessSum = BigDecimal.ZERO, drawdownSum = BigDecimal.ZERO;
        boolean missingBenchmark = false;
        for (RollingBacktestWindowVO window : result.getWindows()) {
            if (Boolean.TRUE.equals(window.getQualified())) qualified++;
            returnSum = returnSum.add(value(window.getValidationReturnPct()));
            excessSum = excessSum.add(value(window.getExcessReturnPct()));
            drawdownSum = drawdownSum.add(value(window.getMaxDrawdownPct()));
            if (window.getBenchmarkReturnPct() == null) missingBenchmark = true;
        }
        result.setWindowCount(count); result.setQualifiedWindowCount(qualified);
        result.setAverageValidationReturnPct(average(returnSum, count));
        result.setAverageExcessReturnPct(average(excessSum, count));
        result.setAverageMaxDrawdownPct(average(drawdownSum, count));
        if (count < 3 || missingBenchmark) {
            result.setConclusion("NEED_MORE_DATA"); result.setConclusionLabel("需要更多样本");
            result.setDescription(count < 3 ? "有效滚动窗口不足3个，请扩大日期范围。" : "部分窗口缺少真实市场基准，暂不能形成稳健性结论。");
        } else if (Boolean.TRUE.equals(result.getSensitivityRisk()) || qualified * 3 < count * 2) {
            result.setConclusion("UNSTABLE"); result.setConclusionLabel("不稳定");
            result.setDescription(Boolean.TRUE.equals(result.getSensitivityRisk())
                    ? "参数小幅扰动后结果变化明显，存在参数敏感性风险。" : "少于三分之二的验证窗口达到参考线，暂不进入模拟盘。");
        } else {
            result.setConclusion("READY_FOR_PAPER"); result.setConclusionLabel("可进入模拟盘");
            result.setDescription("至少三分之二的验证窗口达标且未发现明显参数敏感性，可以进入模拟盘继续验证，不代表可以直接实盘。");
        }
    }

    public boolean sensitivityRisk(BigDecimal baseAverage, List<BigDecimal> scenarioAverages) {
        if (scenarioAverages == null || scenarioAverages.isEmpty()) return false;
        BigDecimal min = baseAverage, max = baseAverage;
        for (BigDecimal value : scenarioAverages) { min = min.min(value); max = max.max(value); }
        boolean signReversal = min.signum() < 0 && max.signum() > 0;
        BigDecimal threshold = baseAverage.abs().multiply(new BigDecimal("0.50")).max(new BigDecimal("5"));
        return signReversal || max.subtract(min).compareTo(threshold) > 0;
    }

    private String marketRegime(PortfolioBacktestResultVO result) {
        if (!"AVAILABLE".equals(result.getBenchmarkStatus()) || result.getBenchmarkReturnPct() == null) return "UNKNOWN";
        BigDecimal volatility = annualizedVolatility(result.getEquityCurve());
        if (volatility.compareTo(new BigDecimal("25")) >= 0) return "HIGH_VOLATILITY";
        if (result.getBenchmarkReturnPct().compareTo(new BigDecimal("5")) >= 0) return "BULL";
        if (result.getBenchmarkReturnPct().compareTo(new BigDecimal("-5")) <= 0) return "BEAR";
        return "RANGE";
    }

    private BigDecimal annualizedVolatility(List<PortfolioBacktestPointVO> curve) {
        List<Double> returns = new ArrayList<>();
        for (int i = 1; i < curve.size(); i++) {
            BigDecimal previous = curve.get(i - 1).getBenchmarkEquity(), current = curve.get(i).getBenchmarkEquity();
            if (previous != null && current != null && previous.signum() > 0) {
                returns.add(current.divide(previous, 10, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).doubleValue());
            }
        }
        if (returns.size() < 2) return BigDecimal.ZERO;
        double mean = returns.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double variance = returns.stream().mapToDouble(value -> Math.pow(value - mean, 2)).sum() / (returns.size() - 1);
        return BigDecimal.valueOf(Math.sqrt(variance) * Math.sqrt(252) * 100).setScale(2, RoundingMode.HALF_UP);
    }

    private String regimeLabel(String regime) {
        if ("BULL".equals(regime)) return "上涨市场";
        if ("BEAR".equals(regime)) return "下跌市场";
        if ("HIGH_VOLATILITY".equals(regime)) return "高波动市场";
        if ("RANGE".equals(regime)) return "震荡市场";
        return "基准缺失";
    }

    private BigDecimal average(BigDecimal total, int count) {
        return count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }
    private BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    @Getter
    @AllArgsConstructor
    public static class WindowRange {
        private final Integer sequenceNo;
        private final LocalDate trainingStart;
        private final LocalDate trainingEnd;
        private final LocalDate validationStart;
        private final LocalDate validationEnd;
    }
}
