package net.lab1024.sa.admin.module.business.quant.validation.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperFillEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveTradeEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveValidationAccountEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveTradeComparisonVO;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveValidationSummaryVO;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveWeeklyComparisonVO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class QuantLiveReconciliationEngine {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    public LiveTradeComparisonVO compare(QuantLiveTradeEntity actual, QuantPaperFillEntity paper) {
        LiveTradeComparisonVO result = SmartBeanUtil.copy(actual, LiveTradeComparisonVO.class);
        if (paper == null) {
            result.setMatchStatus("UNMATCHED");
            return result;
        }
        result.setMatchStatus("MATCHED");
        result.setPaperTradeDate(paper.getTradeDate());
        result.setPaperQuantity(paper.getQuantity());
        result.setPaperPrice(paper.getFillPrice());
        result.setPaperAmount(paper.getAmount());
        result.setPaperFee(paper.getFee());
        BigDecimal direction = "SELL".equals(actual.getSide()) ? BigDecimal.ONE.negate() : BigDecimal.ONE;
        result.setExecutionDeviationPct(percent(actual.getPrice().subtract(paper.getFillPrice())
                .multiply(direction), paper.getFillPrice()));
        result.setQuantityCompletionPct(percent(actual.getQuantity(), paper.getQuantity()));
        result.setActualFeeRatePct(percent(value(actual.getTotalFee()), actual.getAmount()));
        result.setPaperFeeRatePct(percent(value(paper.getFee()), paper.getAmount()));
        result.setFeeRateDeviationPct(result.getActualFeeRatePct().subtract(result.getPaperFeeRatePct())
                .setScale(4, RoundingMode.HALF_UP));
        result.setTradeDateDeviationDays(ChronoUnit.DAYS.between(paper.getTradeDate(), actual.getTradeTime().toLocalDate()));
        return result;
    }

    public LiveValidationSummaryVO summarize(QuantLiveValidationAccountEntity account,
                                              List<LiveTradeComparisonVO> allTrades) {
        List<LiveTradeComparisonVO> active = allTrades.stream()
                .filter(item -> "ACTIVE".equals(item.getTradeStatus())).collect(Collectors.toList());
        List<LiveTradeComparisonVO> matched = active.stream()
                .filter(item -> "MATCHED".equals(item.getMatchStatus())).collect(Collectors.toList());
        LiveValidationSummaryVO result = new LiveValidationSummaryVO();
        result.setTradeCount(active.size());
        result.setMatchedCount(matched.size());
        result.setUnmatchedCount(active.size() - matched.size());
        result.setMatchRatePct(active.isEmpty() ? BigDecimal.ZERO
                : percent(BigDecimal.valueOf(matched.size()), BigDecimal.valueOf(active.size())));
        result.setAverageExecutionDeviationPct(average(matched, Metric.EXECUTION));
        result.setAverageQuantityCompletionPct(average(matched, Metric.QUANTITY));
        result.setAverageFeeRateDeviationPct(average(matched, Metric.FEE));
        result.setActualTurnover(money(active.stream().map(LiveTradeComparisonVO::getAmount)
                .map(this::value).reduce(BigDecimal.ZERO, BigDecimal::add)));
        result.setActualTotalFee(money(active.stream().map(LiveTradeComparisonVO::getTotalFee)
                .map(this::value).reduce(BigDecimal.ZERO, BigDecimal::add)));
        BigDecimal netCashOutflow = active.stream().map(item -> "BUY".equals(item.getSide())
                        ? value(item.getAmount()).add(value(item.getTotalFee()))
                        : value(item.getAmount()).subtract(value(item.getTotalFee())).negate())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        result.setNetCashOutflow(money(netCashOutflow.max(BigDecimal.ZERO)));
        if (account != null && account.getStageStartDate() != null) {
            BigDecimal capitalLimit = value(account.getInitialCapital()).multiply(BigDecimal.valueOf(account.getCapitalStagePct()))
                    .divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
            result.setPlannedCapitalLimit(capitalLimit);
            int days = (int) Math.max(0, ChronoUnit.DAYS.between(account.getStageStartDate(), LocalDate.now()) + 1);
            result.setDaysAtCurrentStage(days);
            result.setEarliestStageReviewDate(account.getStageStartDate().plusDays(29));
            result.setStageReviewReady(days >= 30);
            if (result.getNetCashOutflow().compareTo(capitalLimit) > 0) {
                result.getWarnings().add("真实成交净投入已超过当前" + account.getCapitalStagePct() + "%资金阶段上限，请暂停新增买入并复核");
            }
        }
        if (result.getUnmatchedCount() > 0) result.getWarnings().add(result.getUnmatchedCount() + "笔真实成交尚未关联模拟成交，暂不计入价格和费率偏差");
        if (result.getTradeCount() < 30) result.getWarnings().add("当前完整样本不足30笔，偏差结果只能作为观察值");
        if (!Boolean.TRUE.equals(result.getStageReviewReady())) result.getWarnings().add("当前资金阶段尚未连续运行30天，不建议提高资金比例");
        return result;
    }

    public List<LiveWeeklyComparisonVO> weekly(List<LiveTradeComparisonVO> allTrades) {
        Map<LocalDate, List<LiveTradeComparisonVO>> groups = allTrades.stream()
                .filter(item -> "ACTIVE".equals(item.getTradeStatus()))
                .collect(Collectors.groupingBy(item -> item.getTradeTime().toLocalDate()
                        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), LinkedHashMap::new, Collectors.toList()));
        List<LiveWeeklyComparisonVO> result = new ArrayList<>();
        for (Map.Entry<LocalDate, List<LiveTradeComparisonVO>> entry : groups.entrySet()) {
            List<LiveTradeComparisonVO> rows = entry.getValue();
            List<LiveTradeComparisonVO> matched = rows.stream().filter(item -> "MATCHED".equals(item.getMatchStatus())).collect(Collectors.toList());
            LiveWeeklyComparisonVO week = new LiveWeeklyComparisonVO();
            week.setWeekStart(entry.getKey());
            week.setWeekEnd(entry.getKey().plusDays(6));
            week.setTradeCount(rows.size());
            week.setMatchedCount(matched.size());
            week.setAverageExecutionDeviationPct(average(matched, Metric.EXECUTION));
            week.setAverageQuantityCompletionPct(average(matched, Metric.QUANTITY));
            week.setActualTurnover(money(rows.stream().map(LiveTradeComparisonVO::getAmount).map(this::value)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)));
            week.setActualTotalFee(money(rows.stream().map(LiveTradeComparisonVO::getTotalFee).map(this::value)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)));
            result.add(week);
        }
        result.sort((a, b) -> b.getWeekStart().compareTo(a.getWeekStart()));
        return result;
    }

    private BigDecimal average(List<LiveTradeComparisonVO> rows, Metric metric) {
        List<BigDecimal> values = rows.stream().map(item -> metric.value(item)).filter(item -> item != null).collect(Collectors.toList());
        return values.isEmpty() ? null : values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(values.size()), 4, RoundingMode.HALF_UP);
    }

    private BigDecimal percent(BigDecimal numerator, BigDecimal denominator) {
        if (numerator == null || denominator == null || denominator.signum() == 0) return BigDecimal.ZERO;
        return numerator.multiply(ONE_HUNDRED).divide(denominator, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal money(BigDecimal value) {
        return value(value).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal value(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private enum Metric {
        EXECUTION { BigDecimal value(LiveTradeComparisonVO item) { return item.getExecutionDeviationPct(); } },
        QUANTITY { BigDecimal value(LiveTradeComparisonVO item) { return item.getQuantityCompletionPct(); } },
        FEE { BigDecimal value(LiveTradeComparisonVO item) { return item.getFeeRateDeviationPct(); } };
        abstract BigDecimal value(LiveTradeComparisonVO item);
    }
}
