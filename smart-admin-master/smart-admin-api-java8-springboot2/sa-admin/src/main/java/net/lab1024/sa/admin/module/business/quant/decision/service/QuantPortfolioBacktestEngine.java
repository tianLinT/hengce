package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.AllArgsConstructor;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.OrderReasonStatVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestHoldingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestOrderVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantCorporateActionEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Shared-cash, deterministic daily portfolio backtest. */
public class QuantPortfolioBacktestEngine {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private final QuantDecisionEngine decisionEngine;
    private final QuantTradeExecutionEngine executionEngine = new QuantTradeExecutionEngine();
    private final QuantCorporateActionBacktestService corporateActionBacktestService = new QuantCorporateActionBacktestService();

    public QuantPortfolioBacktestEngine() {
        this(new QuantDecisionEngine());
    }

    public QuantPortfolioBacktestEngine(QuantDecisionEngine decisionEngine) {
        this.decisionEngine = decisionEngine == null ? new QuantDecisionEngine() : decisionEngine;
    }

    public PortfolioBacktestResultVO run(List<SecurityData> inputs, QuantFactorConfigEntity config,
                                         PortfolioBacktestForm form, Map<LocalDate, BigDecimal> benchmarkCloses) {
        return run(inputs, config, form, benchmarkCloses, Collections.emptyMap());
    }
    public PortfolioBacktestResultVO run(List<SecurityData> inputs, QuantFactorConfigEntity config,
                                         PortfolioBacktestForm form, Map<LocalDate, BigDecimal> benchmarkCloses,
                                         Map<Long, List<QuantCorporateActionEntity>> corporateActions) {
        List<SecurityData> securities = prepareInputs(inputs);
        List<LocalDate> dates = resolveDates(securities, form.getStartDate(), form.getEndDate());
        if (dates.isEmpty()) throw new IllegalArgumentException("组合回测区间内没有可用行情");
        if (form.getStartDate() == null && dates.size() > 250) dates = new ArrayList<>(dates.subList(dates.size() - 250, dates.size()));

        PortfolioBacktestResultVO result = new PortfolioBacktestResultVO();
        result.setStartDate(dates.get(0)); result.setEndDate(dates.get(dates.size() - 1));
        result.setInitialCapital(money(form.getInitialCapital())); result.setSecurityCount(securities.size());
        String adjustType = normalizeAdjustType(form.getAdjustType());
        result.setAdjustType(adjustType);
        result.setIndustryConcentrationStatus("回测结束后根据每日真实持仓计算行业集中度");

        BacktestForm tradeForm = toTradeForm(form);
        Map<Long, PositionState> positions = new LinkedHashMap<>();
        Map<Long, Integer> lastExitDayIndexes = new HashMap<>();
        Map<Long, BigDecimal> lastClose = new HashMap<>();
        BigDecimal cash = form.getInitialCapital();
        BigDecimal totalFee = BigDecimal.ZERO;
        BigDecimal turnover = BigDecimal.ZERO;
        BigDecimal realizedGrossProfit = BigDecimal.ZERO;
        BigDecimal realizedGrossLoss = BigDecimal.ZERO;
        BigDecimal corporateActionCashAmount = BigDecimal.ZERO;
        BigDecimal corporateActionShareDelta = BigDecimal.ZERO;
        int corporateActionCount = 0;
        StringBuilder corporateActionNote = new StringBuilder();
        BigDecimal peak = form.getInitialCapital();
        BigDecimal maxDrawdown = BigDecimal.ZERO;
        int tradeCount = 0;
        int maxObservedPositions = 0;
        BigDecimal maxIndustryConcentrationPct = BigDecimal.ZERO;
        String maxIndustryName = null;
        int maxIndustryPositionCount = 0;
        boolean industryCoverageSeen = false;

        BenchmarkContext benchmark = createBenchmarkContext(benchmarkCloses, dates, form.getInitialCapital());
        for (int dayIndex = 0; dayIndex < dates.size(); dayIndex++) {
            LocalDate date = dates.get(dayIndex);
            Map<Long, QuantDailyQuoteEntity> todayQuotes = new HashMap<>();
            for (SecurityData data : securities) {
                QuantDailyQuoteEntity quote = data.quoteByDate.get(date);
                if (quote != null) {
                    todayQuotes.put(data.security.getSecurityId(), quote);
                    if (quote.getClosePrice() != null && quote.getClosePrice().signum() > 0) lastClose.put(data.security.getSecurityId(), quote.getClosePrice());
                }
            }

            Map<Long, SignalContext> signals = buildSignals(securities, date, config);
            List<Long> heldIds = new ArrayList<>(positions.keySet());
            Collections.sort(heldIds);
            for (Long securityId : heldIds) {
                PositionState position = positions.get(securityId);
                if (position == null) continue;
                QuantCorporateActionBacktestService.Adjustment adjustment = corporateActionBacktestService.apply(
                        date, position.quantity, position.positionCost, position.averagePrice, position.stopLoss,
                        position.targetPrice, cash, corporateActions == null ? null : corporateActions.get(securityId));
                if (adjustment.isApplied()) {
                    cash = cash.add(adjustment.getCashDelta());
                    position.quantity = adjustment.getQuantity();
                    position.positionCost = adjustment.getPositionCost();
                    position.averagePrice = adjustment.getAveragePrice();
                    position.stopLoss = adjustment.getStopLoss();
                    position.targetPrice = adjustment.getTargetPrice();
                    corporateActionCashAmount = corporateActionCashAmount.add(adjustment.getCashDelta());
                    corporateActionShareDelta = corporateActionShareDelta.add(adjustment.getShareDelta());
                    corporateActionCount += adjustment.getActionCount();
                    appendCorporateActionNote(corporateActionNote, date, position.data.security, adjustment.getNote());
                }
            }
            Map<Long, Boolean> soldToday = new HashMap<>();

            for (Long securityId : heldIds) {
                PositionState position = positions.get(securityId);
                SecurityData data = position.data;
                QuantDailyQuoteEntity quote = todayQuotes.get(securityId);
                SignalContext signal = signals.get(securityId);
                String reason = null;
                BigDecimal rawPrice = null;
                String eligibilityCode = data.eligibilityCodes.get(date);
                if ("NOT_LISTED".equals(eligibilityCode) && quote == null) {
                    result.getOrders().add(writeOffOrder(data.security, date, position));
                    realizedGrossLoss = realizedGrossLoss.add(position.positionCost);
                    position.quantity = BigDecimal.ZERO;
                    position.positionCost = BigDecimal.ZERO;
                    positions.remove(securityId);
                    lastExitDayIndexes.put(securityId, dayIndex);
                    soldToday.put(securityId, true);
                    tradeCount++;
                    continue;
                }
                boolean stop = quote != null && quote.getLowPrice() != null && position.stopLoss != null
                        && quote.getLowPrice().compareTo(position.stopLoss) <= 0;
                boolean target = quote != null && quote.getHighPrice() != null && position.targetPrice != null
                        && quote.getHighPrice().compareTo(position.targetPrice) >= 0;
                if (requiresStatusExit(eligibilityCode) && quote != null) {
                    rawPrice = quote.getOpenPrice();
                    reason = "历史状态变为ST或退市，优先退出";
                } else if (stop) {
                    rawPrice = quote.getOpenPrice() != null && quote.getOpenPrice().compareTo(position.stopLoss) < 0
                            ? quote.getOpenPrice() : position.stopLoss;
                    reason = target ? "同日止损止盈均触发，保守按ATR止损" : "ATR止损";
                } else if (target) {
                    rawPrice = position.targetPrice; reason = "ATR止盈";
                } else if (signal != null && signal.score < config.getSellScore()) {
                    rawPrice = quote == null ? BigDecimal.ZERO : quote.getOpenPrice(); reason = "评分转弱，清仓";
                } else if (signal != null && signal.score < config.getHoldScore()) {
                    rawPrice = quote == null ? BigDecimal.ZERO : quote.getOpenPrice(); reason = "评分转弱，减仓" + config.getReducePositionPct() + "%";
                } else if (dayIndex - position.buyDayIndex >= config.getMaxHoldingDays()) {
                    rawPrice = quote == null ? BigDecimal.ZERO : quote.getOpenPrice(); reason = "达到最大持有天数";
                }
                if (reason == null) continue;

                boolean partial = reason.contains("减仓");
                BigDecimal requested = partial ? boardLot(position.quantity.multiply(BigDecimal.valueOf(config.getReducePositionPct()))
                        .divide(ONE_HUNDRED, 0, RoundingMode.UP), data.security.getSecurityType()) : position.quantity;
                if (requested.signum() <= 0) continue;
                QuantDailyQuoteEntity executableQuote = quote == null ? blankQuote(date) : quote;
                QuantTradeExecutionEngine.Execution execution = executionEngine.sell(data.security, executableQuote,
                        signal == null ? date.minusDays(1) : signal.signalDate, position.lastBuyDate,
                        requested.min(position.quantity), rawPrice == null ? BigDecimal.ZERO : rawPrice, tradeForm, reason);
                result.getOrders().add(toOrder(data.security, execution, requested, signal));
                if (!execution.isAccepted()) continue;

                BigDecimal gross = execution.getPrice().multiply(execution.getQuantity());
                BigDecimal costBasis = position.positionCost.multiply(execution.getQuantity())
                        .divide(position.quantity, 8, RoundingMode.HALF_UP);
                BigDecimal realizedProfit = gross.subtract(execution.getFee()).subtract(costBasis);
                if (realizedProfit.signum() > 0) realizedGrossProfit = realizedGrossProfit.add(realizedProfit);
                else if (realizedProfit.signum() < 0) realizedGrossLoss = realizedGrossLoss.add(realizedProfit.abs());
                cash = cash.add(gross.subtract(execution.getFee()));
                position.positionCost = position.positionCost.subtract(costBasis).max(BigDecimal.ZERO);
                position.quantity = position.quantity.subtract(execution.getQuantity());
                totalFee = totalFee.add(execution.getFee()); turnover = turnover.add(gross); tradeCount++;
                soldToday.put(securityId, true);
                if (position.quantity.signum() == 0) {
                    positions.remove(securityId);
                    lastExitDayIndexes.put(securityId, dayIndex);
                }
            }

            List<BuyCandidate> candidates = new ArrayList<>();
            for (SecurityData data : securities) {
                SignalContext signal = signals.get(data.security.getSecurityId());
                if (signal != null && signal.score >= config.getBuyScore()
                        && isEligible(data, date)
                        && !Boolean.TRUE.equals(soldToday.get(data.security.getSecurityId()))) {
                    candidates.add(new BuyCandidate(data, signal));
                }
            }
            candidates.sort(Comparator.comparingInt((BuyCandidate item) -> item.signal.score).reversed()
                    .thenComparing(item -> item.data.security.getSecurityId()));

            for (BuyCandidate candidate : candidates) {
                SecurityData data = candidate.data;
                Long securityId = data.security.getSecurityId();
                Integer lastExitDayIndex = lastExitDayIndexes.get(securityId);
                if (lastExitDayIndex != null && dayIndex - lastExitDayIndex <= config.getCooldownDays()) continue;
                PositionState existing = positions.get(securityId);
                QuantDailyQuoteEntity quote = todayQuotes.get(securityId);
                if (existing == null && positions.size() >= form.getMaxPositions()) {
                    result.getOrders().add(rejectedOrder(data.security, date, candidate.signal, "达到最大持仓数量"));
                    continue;
                }
                BigDecimal marketValue = portfolioMarketValue(positions, todayQuotes, lastClose);
                BigDecimal totalCap = form.getInitialCapital().multiply(form.getMaxTotalPositionPct())
                        .divide(ONE_HUNDRED, 8, RoundingMode.DOWN);
                BigDecimal remainingTotalCap = totalCap.subtract(marketValue).max(BigDecimal.ZERO);
                if (remainingTotalCap.compareTo(new BigDecimal("1")) < 0) {
                    result.getOrders().add(rejectedOrder(data.security, date, candidate.signal, "达到组合总仓位上限"));
                    continue;
                }

                QuantDailyQuoteEntity executableQuote = quote == null ? blankQuote(date) : quote;
                BigDecimal referencePrice = quote == null ? BigDecimal.ZERO : quote.getOpenPrice();
                BigDecimal atr = candidate.signal.metrics.getAtr14() == null
                        ? referencePrice.multiply(new BigDecimal("0.03")) : candidate.signal.metrics.getAtr14();
                BigDecimal estimatedPrice = referencePrice.multiply(BigDecimal.ONE.add(form.getSlippageRate()));
                BigDecimal stopLoss = estimatedPrice.subtract(atr.multiply(config.getAtrStopMultiplier()))
                        .max(estimatedPrice.multiply(new BigDecimal("0.85")));
                BigDecimal available = cash.min(remainingTotalCap);
                QuantTradeExecutionEngine.Execution execution = executionEngine.buy(data.security, executableQuote,
                        candidate.signal.signalDate, available, existing == null ? BigDecimal.ZERO : existing.quantity,
                        existing == null ? BigDecimal.ZERO : existing.positionCost, stopLoss, tradeForm);
                result.getOrders().add(toOrder(data.security, execution, execution.getQuantity(), candidate.signal));
                if (!execution.isAccepted()) continue;

                BigDecimal amount = execution.getPrice().multiply(execution.getQuantity());
                if (existing == null) {
                    existing = new PositionState(data); existing.buyDayIndex = dayIndex;
                    existing.firstBuyDate = date; positions.put(securityId, existing);
                }
                BigDecimal oldGross = existing.averagePrice.multiply(existing.quantity);
                BigDecimal newQuantity = existing.quantity.add(execution.getQuantity());
                existing.averagePrice = oldGross.add(amount).divide(newQuantity, 8, RoundingMode.HALF_UP);
                existing.quantity = newQuantity;
                existing.positionCost = existing.positionCost.add(amount).add(execution.getFee());
                existing.stopLoss = stopLoss;
                existing.targetPrice = execution.getPrice().add(atr.multiply(config.getAtrTakeProfitMultiplier()));
                existing.lastBuyDate = date;
                cash = cash.subtract(amount.add(execution.getFee()));
                totalFee = totalFee.add(execution.getFee()); turnover = turnover.add(amount);
            }

            BigDecimal marketValue = portfolioMarketValue(positions, todayQuotes, lastClose);
            BigDecimal equity = cash.add(marketValue);
            if (cash.signum() < 0) throw new IllegalStateException("组合回测出现负现金");
            peak = peak.max(equity);
            maxDrawdown = maxDrawdown.min(equity.subtract(peak).divide(peak, 8, RoundingMode.HALF_UP));
            BigDecimal benchmarkEquity = benchmark.equity(date);
            result.getEquityCurve().add(point(date, cash, marketValue, equity, positions.size(), benchmarkEquity, form.getInitialCapital()));
            addHoldingSnapshots(result, date, positions, todayQuotes, lastClose, equity);
            IndustryExposure industryExposure = industryExposure(positions, todayQuotes, lastClose, equity);
            if (industryExposure.isAvailable()) {
                industryCoverageSeen = true;
                if (industryExposure.getPercent().compareTo(maxIndustryConcentrationPct) > 0) {
                    maxIndustryConcentrationPct = industryExposure.getPercent();
                    maxIndustryName = industryExposure.getIndustryName();
                    maxIndustryPositionCount = industryExposure.getPositionCount();
                }
            }
            maxObservedPositions = Math.max(maxObservedPositions, positions.size());
        }

        PortfolioBacktestPointVO last = result.getEquityCurve().get(result.getEquityCurve().size() - 1);
        result.setFinalCash(last.getCash()); result.setFinalEquity(last.getTotalEquity());
        result.setTotalReturnPct(percent(last.getTotalEquity().subtract(form.getInitialCapital()), form.getInitialCapital()));
        long calendarDays = Math.max(1, ChronoUnit.DAYS.between(result.getStartDate(), result.getEndDate()));
        double annualized = Math.pow(last.getTotalEquity().divide(form.getInitialCapital(), 10, RoundingMode.HALF_UP).doubleValue(), 365.0 / calendarDays) - 1;
        result.setAnnualizedReturnPct(BigDecimal.valueOf(annualized * 100).setScale(2, RoundingMode.HALF_UP));
        result.setSortinoRatio(sortino(result.getEquityCurve()));
        result.setMaxDrawdownPct(maxDrawdown.multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP));
        result.setSharpeRatio(sharpe(result.getEquityCurve()));
        result.setCalmarRatio(result.getMaxDrawdownPct().signum() == 0 ? BigDecimal.ZERO
                : result.getAnnualizedReturnPct().divide(result.getMaxDrawdownPct().abs(), 2, RoundingMode.HALF_UP));
        result.setTurnoverRatePct(turnover.divide(form.getInitialCapital(), 8, RoundingMode.HALF_UP)
                .multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP));
        result.setTotalFee(money(totalFee));
        result.setFeeRatioPct(turnover.signum() == 0 ? BigDecimal.ZERO : percent(totalFee, turnover));
        result.setProfitFactor(realizedGrossLoss.signum() == 0 ? null
                : realizedGrossProfit.divide(realizedGrossLoss, 2, RoundingMode.HALF_UP));
        result.setTradeCount(tradeCount);
        result.setFailedOrderCount((int) result.getOrders().stream().filter(item -> "FAILED".equals(item.getStatus())).count());
        result.setPartialOrderCount((int) result.getOrders().stream().filter(item -> "PARTIAL_FILLED".equals(item.getStatus())).count());
        result.setCancelledOrderCount((int) result.getOrders().stream().filter(item -> "CANCELLED".equals(item.getStatus())).count());
        result.setFailedOrderStats(orderReasonStats(result.getOrders(), "FAILED"));
        result.setPartialOrderStats(orderReasonStats(result.getOrders(), "PARTIAL_FILLED"));
        result.setMaxObservedPositionCount(maxObservedPositions);
        result.setBenchmarkStatus(benchmark.available ? "AVAILABLE" : "MISSING");
        result.setBenchmarkNote(benchmark.available ? "使用真实指数日线，并按组合回测交易日对齐" : "未取得真实指数日线，不使用任何标的收益冒充市场基准");
        result.setBenchmarkReturnPct(benchmark.returnPct());
        result.setExcessReturnPct(benchmark.available ? result.getTotalReturnPct().subtract(result.getBenchmarkReturnPct()) : null);
        result.setCorporateActionCount(corporateActionCount);
        result.setCorporateActionCashAmount(money(corporateActionCashAmount));
        result.setCorporateActionShareDelta(corporateActionShareDelta);
        result.setCorporateActionNote(resolveCorporateActionNote(adjustType, corporateActionNote));
        result.setIndustryConcentrationStatus(industryConcentrationStatus(industryCoverageSeen, maxIndustryName,
                maxIndustryConcentrationPct, maxIndustryPositionCount));
        result.setExecutionAuditNote("前一交易日信号、下一交易日开盘撮合；执行T+1、停牌、涨跌停、100股整手、佣金最低值、印花税、过户费、滑点、成交额参与率、现金与仓位上限；复权口径：" + adjustTypeName(adjustType) + "。");
        return result;
    }


    private String normalizeAdjustType(String adjustType) {
        if ("forward_additive".equalsIgnoreCase(adjustType) || "none".equalsIgnoreCase(adjustType)) return adjustType.toLowerCase();
        return "forward";
    }

    private String adjustTypeName(String adjustType) {
        if ("none".equalsIgnoreCase(adjustType)) return "不复权+企业行为";
        if ("forward_additive".equalsIgnoreCase(adjustType)) return "差值前复权";
        return "前复权";
    }

    private String resolveCorporateActionNote(String adjustType, StringBuilder note) {
        if (!corporateActionBacktestService.enabledForAdjustType(adjustType)) {
            return "当前使用" + adjustTypeName(adjustType) + "价格序列，分红送转已体现在价格口径中，组合回测不重复叠加企业行为。";
        }
        if (note.length() == 0) return "当前使用不复权价格序列，回测区间内未匹配到企业行为事件。";
        return note.length() > 500 ? note.substring(0, 500) : note.toString();
    }

    private void appendCorporateActionNote(StringBuilder builder, LocalDate tradeDate, QuantSecurityEntity security, String note) {
        if (note == null || note.trim().isEmpty()) return;
        if (builder.length() > 0) builder.append("；");
        builder.append(tradeDate).append(" ").append(security.getSymbol()).append(" ").append(note);
    }

    private List<OrderReasonStatVO> orderReasonStats(List<PortfolioBacktestOrderVO> orders, String status) {
        Map<String, Integer> grouped = new HashMap<>();
        for (PortfolioBacktestOrderVO order : orders) {
            if (!status.equals(order.getStatus())) continue;
            String reason = normalizeOrderReason(order.getReason());
            grouped.put(reason, grouped.getOrDefault(reason, 0) + 1);
        }
        List<OrderReasonStatVO> result = new ArrayList<>();
        grouped.entrySet().stream()
                .sorted((left, right) -> right.getValue().compareTo(left.getValue()))
                .forEach(entry -> {
                    OrderReasonStatVO item = new OrderReasonStatVO();
                    item.setStatus(status); item.setReason(entry.getKey()); item.setCount(entry.getValue());
                    result.add(item);
                });
        return result;
    }

    private String normalizeOrderReason(String reason) {
        if (reason == null || reason.trim().isEmpty()) return "未记录原因";
        String normalized = reason.trim();
        int separator = normalized.indexOf("，");
        if (separator > 0) normalized = normalized.substring(0, separator);
        separator = normalized.indexOf(";");
        if (separator > 0) normalized = normalized.substring(0, separator);
        return normalized.length() > 80 ? normalized.substring(0, 80) : normalized;
    }
    private List<SecurityData> prepareInputs(List<SecurityData> inputs) {
        List<SecurityData> result = new ArrayList<>();
        if (inputs != null) result.addAll(inputs);
        result.sort(Comparator.comparing(item -> item.security.getSecurityId()));
        for (SecurityData data : result) {
            data.quotes.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
            data.quoteByDate = new HashMap<>();
            for (QuantDailyQuoteEntity quote : data.quotes) data.quoteByDate.put(quote.getTradeDate(), quote);
        }
        return result;
    }

    private List<LocalDate> resolveDates(List<SecurityData> securities, LocalDate start, LocalDate end) {
        TreeSet<LocalDate> dates = new TreeSet<>();
        for (SecurityData data : securities) for (QuantDailyQuoteEntity quote : data.quotes) {
            if ((start == null || !quote.getTradeDate().isBefore(start)) && (end == null || !quote.getTradeDate().isAfter(end))) dates.add(quote.getTradeDate());
        }
        return new ArrayList<>(dates);
    }

    private Map<Long, SignalContext> buildSignals(List<SecurityData> securities, LocalDate date, QuantFactorConfigEntity config) {
        Map<Long, SignalContext> result = new HashMap<>();
        for (SecurityData data : securities) {
            int index = priorIndex(data.quotes, date);
            if (index < 59) continue;
            if (!isEligible(data, data.quotes.get(index).getTradeDate())) continue;
            QuantDecisionEngine.Metrics metrics = decisionEngine.evaluate(data.quotes, index, config, data.security.getSecurityType());
            if (metrics.isSufficient()) result.put(data.security.getSecurityId(), new SignalContext(metrics.getScore(), data.quotes.get(index).getTradeDate(), metrics));
        }
        return result;
    }

    private boolean isEligible(SecurityData data, LocalDate date) {
        return data == null || date == null || !data.eligibilityCodes.containsKey(date)
                || "ELIGIBLE".equals(data.eligibilityCodes.get(date));
    }

    private boolean requiresStatusExit(String code) {
        return "ST_OR_DELISTING".equals(code) || "NOT_LISTED".equals(code);
    }

    private int priorIndex(List<QuantDailyQuoteEntity> quotes, LocalDate date) {
        int low = 0, high = quotes.size() - 1, result = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (quotes.get(mid).getTradeDate().isBefore(date)) { result = mid; low = mid + 1; }
            else high = mid - 1;
        }
        return result;
    }

    private BacktestForm toTradeForm(PortfolioBacktestForm source) {
        BacktestForm form = new BacktestForm();
        form.setInitialCapital(source.getInitialCapital()); form.setMaxTotalPositionPct(new BigDecimal("100"));
        form.setMaxSinglePositionPct(source.getMaxSinglePositionPct()); form.setRiskBudgetPct(source.getRiskBudgetPct());
        form.setCommissionRate(source.getCommissionRate()); form.setMinimumCommission(source.getMinimumCommission());
        form.setStampDutyRate(source.getStampDutyRate()); form.setTransferFeeRate(source.getTransferFeeRate());
        form.setSlippageRate(source.getSlippageRate()); form.setMaxParticipationPct(source.getMaxParticipationPct()); return form;
    }

    private PortfolioBacktestOrderVO toOrder(QuantSecurityEntity security, QuantTradeExecutionEngine.Execution execution,
                                             BigDecimal requested, SignalContext signal) {
        PortfolioBacktestOrderVO order = new PortfolioBacktestOrderVO();
        order.setSignalDate(execution.getSignalDate()); order.setTradeDate(execution.getOrderDate());
        order.setSecurityId(security.getSecurityId()); order.setSymbol(security.getSymbol()); order.setSecurityName(security.getSecurityName());
        order.setSide(execution.getSide()); order.setStatus(execution.isAccepted() ? (execution.isPartial() ? "PARTIAL_FILLED" : "FILLED") : "FAILED");
        order.setRequestedQuantity(requested); order.setFilledQuantity(execution.isAccepted() ? execution.getQuantity() : BigDecimal.ZERO);
        order.setFillPrice(execution.isAccepted() ? price(execution.getPrice()) : null);
        order.setAmount(execution.isAccepted() ? money(execution.getPrice().multiply(execution.getQuantity())) : BigDecimal.ZERO);
        order.setFee(execution.isAccepted() ? money(execution.getFee()) : BigDecimal.ZERO);
        order.setScore(signal == null ? null : signal.score); order.setReason(execution.getReason()); return order;
    }

    private PortfolioBacktestOrderVO rejectedOrder(QuantSecurityEntity security, LocalDate date, SignalContext signal, String reason) {
        PortfolioBacktestOrderVO order = new PortfolioBacktestOrderVO();
        order.setSignalDate(signal.signalDate); order.setTradeDate(date); order.setSecurityId(security.getSecurityId());
        order.setSymbol(security.getSymbol()); order.setSecurityName(security.getSecurityName()); order.setSide("BUY");
        order.setStatus("FAILED"); order.setRequestedQuantity(BigDecimal.ZERO); order.setFilledQuantity(BigDecimal.ZERO);
        order.setAmount(BigDecimal.ZERO); order.setFee(BigDecimal.ZERO); order.setScore(signal.score); order.setReason(reason); return order;
    }

    private PortfolioBacktestOrderVO writeOffOrder(QuantSecurityEntity security, LocalDate date, PositionState position) {
        PortfolioBacktestOrderVO order = new PortfolioBacktestOrderVO();
        order.setSignalDate(date); order.setTradeDate(date); order.setSecurityId(security.getSecurityId());
        order.setSymbol(security.getSymbol()); order.setSecurityName(security.getSecurityName()); order.setSide("SELL");
        order.setStatus("WRITTEN_OFF"); order.setRequestedQuantity(position.quantity); order.setFilledQuantity(position.quantity);
        order.setFillPrice(BigDecimal.ZERO.setScale(4)); order.setAmount(BigDecimal.ZERO); order.setFee(BigDecimal.ZERO);
        order.setReason("可靠历史状态已退市且无可交易行情，按零值保守核销");
        return order;
    }

    private BigDecimal portfolioMarketValue(Map<Long, PositionState> positions, Map<Long, QuantDailyQuoteEntity> today,
                                            Map<Long, BigDecimal> lastClose) {
        BigDecimal result = BigDecimal.ZERO;
        for (PositionState position : positions.values()) {
            QuantDailyQuoteEntity quote = today.get(position.data.security.getSecurityId());
            BigDecimal close = quote != null && quote.getClosePrice() != null ? quote.getClosePrice() : lastClose.get(position.data.security.getSecurityId());
            if (close != null) result = result.add(close.multiply(position.quantity));
        }
        return result;
    }

    private IndustryExposure industryExposure(Map<Long, PositionState> positions, Map<Long, QuantDailyQuoteEntity> today,
                                              Map<Long, BigDecimal> lastClose, BigDecimal equity) {
        IndustryExposure exposure = new IndustryExposure();
        if (positions == null || positions.isEmpty() || equity == null || equity.signum() <= 0) return exposure;
        Map<String, BigDecimal> amountMap = new HashMap<>();
        Map<String, Integer> countMap = new HashMap<>();
        for (PositionState position : positions.values()) {
            String industryName = industryName(position);
            if (industryName == null) continue;
            Long id = position.data.security.getSecurityId();
            QuantDailyQuoteEntity quote = today.get(id);
            BigDecimal close = quote != null && quote.getClosePrice() != null ? quote.getClosePrice() : lastClose.get(id);
            if (close == null || close.signum() <= 0 || position.quantity == null || position.quantity.signum() <= 0) continue;
            BigDecimal marketValue = close.multiply(position.quantity);
            amountMap.put(industryName, amountMap.getOrDefault(industryName, BigDecimal.ZERO).add(marketValue));
            countMap.put(industryName, countMap.getOrDefault(industryName, 0) + 1);
        }
        for (Map.Entry<String, BigDecimal> entry : amountMap.entrySet()) {
            BigDecimal pct = percent(entry.getValue(), equity);
            if (!exposure.isAvailable() || pct.compareTo(exposure.getPercent()) > 0) {
                exposure.setIndustryName(entry.getKey());
                exposure.setPercent(pct);
                exposure.setPositionCount(countMap.getOrDefault(entry.getKey(), 0));
            }
        }
        return exposure;
    }

    private String industryConcentrationStatus(boolean available, String industryName, BigDecimal percent, int count) {
        if (!available || industryName == null) return "行业集中度不可计算：回测持仓标的缺少行业字段，请先在标的中心补齐行业/风格";
        String level = percent.compareTo(new BigDecimal("40")) >= 0 ? "偏高，建议复核组合行业暴露"
                : percent.compareTo(new BigDecimal("30")) >= 0 ? "需关注" : "可接受";
        return "最大行业集中度：" + industryName + " " + percent.stripTrailingZeros().toPlainString()
                + "%；峰值行业持仓 " + count + " 只，状态：" + level;
    }

    private String industryName(PositionState position) {
        if (position == null || position.data == null || position.data.security == null) return null;
        String industryName = position.data.security.getIndustryName();
        if (industryName == null) return null;
        industryName = industryName.trim();
        return industryName.isEmpty() ? null : industryName;
    }
    private void addHoldingSnapshots(PortfolioBacktestResultVO result, LocalDate date, Map<Long, PositionState> positions,
                                     Map<Long, QuantDailyQuoteEntity> today, Map<Long, BigDecimal> lastClose, BigDecimal equity) {
        List<PositionState> states = new ArrayList<>(positions.values());
        states.sort(Comparator.comparing(item -> item.data.security.getSecurityId()));
        for (PositionState position : states) {
            Long id = position.data.security.getSecurityId();
            QuantDailyQuoteEntity quote = today.get(id);
            BigDecimal close = quote != null && quote.getClosePrice() != null ? quote.getClosePrice() : lastClose.get(id);
            if (close == null) continue;
            BigDecimal marketValue = close.multiply(position.quantity);
            PortfolioBacktestHoldingVO holding = new PortfolioBacktestHoldingVO();
            holding.setTradeDate(date); holding.setSecurityId(id); holding.setSymbol(position.data.security.getSymbol());
            holding.setSecurityName(position.data.security.getSecurityName()); holding.setQuantity(position.quantity);
            holding.setAverageCost(price(position.averagePrice)); holding.setClosePrice(price(close)); holding.setMarketValue(money(marketValue));
            holding.setUnrealizedProfit(money(marketValue.subtract(position.positionCost)));
            holding.setPositionPct(percent(marketValue, equity)); result.getHoldings().add(holding);
        }
    }

    private PortfolioBacktestPointVO point(LocalDate date, BigDecimal cash, BigDecimal marketValue, BigDecimal equity,
                                           int count, BigDecimal benchmark, BigDecimal initialCapital) {
        PortfolioBacktestPointVO point = new PortfolioBacktestPointVO();
        point.setTradeDate(date); point.setCash(money(cash)); point.setMarketValue(money(marketValue));
        point.setTotalEquity(money(equity)); point.setPositionPct(percent(marketValue, equity)); point.setPositionCount(count);
        point.setBenchmarkEquity(benchmark == null ? null : money(benchmark)); return point;
    }

    private QuantDailyQuoteEntity blankQuote(LocalDate date) {
        QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity(); quote.setTradeDate(date); return quote;
    }

    private BigDecimal boardLot(BigDecimal quantity, String type) {
        BigDecimal lot = ("STOCK".equalsIgnoreCase(type) || "ETF".equalsIgnoreCase(type)) ? new BigDecimal("100") : BigDecimal.ONE;
        return quantity.divide(lot, 0, RoundingMode.DOWN).multiply(lot);
    }

    private BigDecimal sharpe(List<PortfolioBacktestPointVO> curve) {
        if (curve.size() < 3) return BigDecimal.ZERO;
        List<Double> returns = new ArrayList<>();
        for (int i = 1; i < curve.size(); i++) {
            BigDecimal previous = curve.get(i - 1).getTotalEquity(), current = curve.get(i).getTotalEquity();
            if (previous.signum() > 0) returns.add(current.divide(previous, 10, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).doubleValue());
        }
        double mean = returns.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double variance = returns.stream().mapToDouble(value -> Math.pow(value - mean, 2)).sum() / Math.max(1, returns.size() - 1);
        return variance <= 0 ? BigDecimal.ZERO : BigDecimal.valueOf(mean / Math.sqrt(variance) * Math.sqrt(252)).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal sortino(List<PortfolioBacktestPointVO> curve) {
        if (curve.size() < 3) return null;
        List<Double> returns = new ArrayList<>();
        for (int i = 1; i < curve.size(); i++) {
            BigDecimal previous = curve.get(i - 1).getTotalEquity(), current = curve.get(i).getTotalEquity();
            if (previous.signum() > 0) returns.add(current.divide(previous, 10, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).doubleValue());
        }
        if (returns.isEmpty()) return null;
        double mean = returns.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double downsideVariance = returns.stream().mapToDouble(value -> Math.pow(Math.min(0, value), 2)).sum() / returns.size();
        return downsideVariance <= 0 ? null
                : BigDecimal.valueOf(mean / Math.sqrt(downsideVariance) * Math.sqrt(252)).setScale(2, RoundingMode.HALF_UP);
    }

    private BenchmarkContext createBenchmarkContext(Map<LocalDate, BigDecimal> closes, List<LocalDate> dates, BigDecimal initial) {
        Map<LocalDate, BigDecimal> values = closes == null ? Collections.emptyMap() : closes;
        BigDecimal base = null;
        for (LocalDate date : dates) if (values.get(date) != null && values.get(date).signum() > 0) { base = values.get(date); break; }
        return new BenchmarkContext(values, base, initial);
    }

    private BigDecimal percent(BigDecimal value, BigDecimal base) {
        return base == null || base.signum() == 0 ? BigDecimal.ZERO : value.multiply(ONE_HUNDRED).divide(base, 2, RoundingMode.HALF_UP);
    }
    private BigDecimal money(BigDecimal value) { return value == null ? BigDecimal.ZERO : value.setScale(2, RoundingMode.HALF_UP); }
    private BigDecimal price(BigDecimal value) { return value == null ? null : value.max(BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP); }

    @Data
    private static class IndustryExposure {
        private String industryName;
        private BigDecimal percent = BigDecimal.ZERO;
        private int positionCount;
        private boolean isAvailable() { return industryName != null && percent != null; }
    }
    @Data
    public static class SecurityData {
        private final QuantSecurityEntity security;
        private final List<QuantDailyQuoteEntity> quotes;
        private Map<LocalDate, QuantDailyQuoteEntity> quoteByDate;
        /** 仅保存历史日期上的非准入原因；空映射表示沿用原有当前股票池口径。 */
        private Map<LocalDate, String> eligibilityCodes = new HashMap<>();
    }

    private static class PositionState {
        private final SecurityData data;
        private BigDecimal quantity = BigDecimal.ZERO;
        private BigDecimal averagePrice = BigDecimal.ZERO;
        private BigDecimal positionCost = BigDecimal.ZERO;
        private BigDecimal stopLoss;
        private BigDecimal targetPrice;
        private LocalDate firstBuyDate;
        private LocalDate lastBuyDate;
        private int buyDayIndex;
        private PositionState(SecurityData data) { this.data = data; }
    }

    @AllArgsConstructor
    private static class SignalContext { private int score; private LocalDate signalDate; private QuantDecisionEngine.Metrics metrics; }
    @AllArgsConstructor
    private static class BuyCandidate { private SecurityData data; private SignalContext signal; }

    private class BenchmarkContext {
        private final Map<LocalDate, BigDecimal> closes;
        private final BigDecimal base;
        private final BigDecimal initial;
        private final boolean available;
        private BigDecimal latest;
        private BenchmarkContext(Map<LocalDate, BigDecimal> closes, BigDecimal base, BigDecimal initial) {
            this.closes = closes; this.base = base; this.initial = initial; this.available = base != null;
        }
        private BigDecimal equity(LocalDate date) {
            BigDecimal value = closes.get(date); if (value != null && value.signum() > 0) latest = value;
            return !available || latest == null ? null : initial.multiply(latest).divide(base, 8, RoundingMode.HALF_UP);
        }
        private BigDecimal returnPct() { return !available || latest == null ? null : percent(latest.subtract(base), base); }
    }
}


