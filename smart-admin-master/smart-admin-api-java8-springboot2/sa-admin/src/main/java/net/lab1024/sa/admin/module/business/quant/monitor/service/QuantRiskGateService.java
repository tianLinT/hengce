package net.lab1024.sa.admin.module.business.quant.monitor.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperAccountDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperFillDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperNavDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperOrderDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPositionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperAccountEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperFillEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperNavEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperOrderEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPositionEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantAlertEventDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantMonitorPolicyDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantMonitorAuditDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantStrategyLifecycleDao;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantAlertEventEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorPolicyEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorAuditEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantStrategyLifecycleEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class QuantRiskGateService {

    private static final BigDecimal DEFAULT_MAX_INDUSTRY_POSITION_PCT = new BigDecimal("30");

    @Resource private QuantRiskGateEngine engine;
    @Resource private QuantMonitorPolicyDao policyDao;
    @Resource private QuantMonitorAuditDao auditDao;
    @Resource private QuantStrategyLifecycleDao lifecycleDao;
    @Resource private QuantAlertEventDao alertDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantDataQualityDao dataQualityDao;
    @Resource private QuantKlineSyncTaskDao syncTaskDao;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantTradeCalendarDao tradeCalendarDao;
    @Resource private QuantPaperAccountDao paperAccountDao;
    @Resource private QuantPaperNavDao paperNavDao;
    @Resource private QuantPaperOrderDao paperOrderDao;
    @Resource private QuantPaperFillDao paperFillDao;
    @Resource private QuantPositionDao quantPositionDao;

    public EvaluationSnapshot evaluateCurrent(String strategyScope, Long strategyRefId) {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return evaluate(employeeId, strategyScope, strategyRefId, true);
    }

    @Transactional(rollbackFor = Exception.class)
    public EvaluationSnapshot evaluate(Long employeeId, String strategyScope, Long strategyRefId, boolean syncAlerts) {
        EvaluationSnapshot snapshot = collect(employeeId, strategyScope, strategyRefId);
        if (syncAlerts) syncAlerts(employeeId, snapshot.getResult());
        return snapshot;
    }

    public QuantMonitorPolicyEntity getOrCreatePolicy(Long employeeId) {
        QuantMonitorPolicyEntity policy = policyDao.selectOne(new LambdaQueryWrapper<QuantMonitorPolicyEntity>()
                .eq(QuantMonitorPolicyEntity::getEmployeeId, employeeId).last("LIMIT 1"));
        if (policy != null) return policy;
        policy = new QuantMonitorPolicyEntity();
        policy.setEmployeeId(employeeId);
        policy.setMaxStaleTradingDays(1);
        policy.setMinCompleteRatioPct(new BigDecimal("90"));
        policy.setTaskFailureThreshold(3);
        policy.setMaxDailyBuyAmountPct(new BigDecimal("20"));
        policy.setMaxDailyLossPct(new BigDecimal("3"));
        policy.setMaxDrawdownPct(new BigDecimal("15"));
        policy.setMaxConsecutiveLosses(5);
        policy.setEnabledFlag(true);
        policy.setCreateTime(LocalDateTime.now());
        policy.setUpdateTime(LocalDateTime.now());
        policyDao.insert(policy);
        return policy;
    }

    private EvaluationSnapshot collect(Long employeeId, String strategyScope, Long strategyRefId) {
        EvaluationSnapshot snapshot = new EvaluationSnapshot();
        QuantMonitorPolicyEntity policy = getOrCreatePolicy(employeeId);
        snapshot.setPolicy(policy);

        QuantDailyQuoteEntity latestQuote = dailyQuoteDao.selectOne(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate).last("LIMIT 1"));
        LocalDate latestQuoteDate = latestQuote == null ? null : latestQuote.getTradeDate();
        LocalDate expectedDate = tradeCalendarDao.selectLatestTradingDate();
        if (expectedDate == null || latestQuoteDate != null && latestQuoteDate.isAfter(expectedDate)) expectedDate = latestQuoteDate;
        int staleDays = latestQuoteDate == null || expectedDate == null ? Integer.MAX_VALUE
                : tradeCalendarDao.selectCount(new LambdaQueryWrapper<net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantTradeCalendarEntity>()
                .eq(net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantTradeCalendarEntity::getMarket, "CN")
                .eq(net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantTradeCalendarEntity::getTradingDayFlag, true)
                .gt(net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantTradeCalendarEntity::getTradeDate, latestQuoteDate)
                .le(net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantTradeCalendarEntity::getTradeDate, expectedDate)).intValue();
        snapshot.setExpectedTradeDate(expectedDate);
        snapshot.setLatestQuoteDate(latestQuoteDate);
        snapshot.setStaleTradingDays(staleDays == Integer.MAX_VALUE ? 0 : staleDays);

        int qualityTotal = securityDao.selectCount(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .eq(QuantSecurityEntity::getListedFlag, true)
                .in(QuantSecurityEntity::getSecurityType, "STOCK", "ETF")).intValue();
        int completeCount = dataQualityDao.countCompleteListedSecurities();
        BigDecimal completeRatio = qualityTotal == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(completeCount).multiply(new BigDecimal("100"))
                .divide(BigDecimal.valueOf(qualityTotal), 2, RoundingMode.HALF_UP);
        snapshot.setQualityTotalCount(qualityTotal);
        snapshot.setCompleteCount(completeCount);
        snapshot.setCompleteRatioPct(completeRatio);

        List<QuantKlineSyncTaskEntity> tasks = syncTaskDao.selectList(new LambdaQueryWrapper<QuantKlineSyncTaskEntity>()
                .orderByDesc(QuantKlineSyncTaskEntity::getTaskId).last("LIMIT 20"));
        int failures = 0;
        for (QuantKlineSyncTaskEntity task : tasks) {
            if (!"FAILED".equals(task.getTaskStatus())) break;
            failures++;
        }
        snapshot.setConsecutiveTaskFailures(failures);
        if (!tasks.isEmpty()) {
            QuantKlineSyncTaskEntity latestTask = tasks.get(0);
            snapshot.setLatestTaskStatus(latestTask.getTaskStatus());
            snapshot.setLatestTaskMessage(latestTask.getMessage());
            snapshot.setLatestTaskTime(latestTask.getFinishTime() == null ? latestTask.getUpdateTime() : latestTask.getFinishTime());
        }

        QuantPaperAccountEntity account = paperAccountDao.selectOne(new LambdaQueryWrapper<QuantPaperAccountEntity>()
                .eq(QuantPaperAccountEntity::getEmployeeId, employeeId)
                .orderByDesc(QuantPaperAccountEntity::getAccountId).last("LIMIT 1"));
        if (account != null) fillAccountSnapshot(snapshot, account);

        String strategyState = null;
        if (strategyScope != null && strategyRefId != null) {
            QuantStrategyLifecycleEntity lifecycle = lifecycleDao.selectOne(new LambdaQueryWrapper<QuantStrategyLifecycleEntity>()
                    .eq(QuantStrategyLifecycleEntity::getEmployeeId, employeeId)
                    .eq(QuantStrategyLifecycleEntity::getStrategyScope, strategyScope)
                    .eq(QuantStrategyLifecycleEntity::getStrategyRefId, strategyRefId).last("LIMIT 1"));
            strategyState = lifecycle == null ? null : lifecycle.getStrategyState();
        }

        QuantRiskGateEngine.Input input = new QuantRiskGateEngine.Input();
        input.setPolicyEnabled(Boolean.TRUE.equals(policy.getEnabledFlag()));
        input.setQuoteDataPresent(latestQuoteDate != null);
        input.setExpectedTradeDateText(expectedDate == null ? null : expectedDate.toString());
        input.setStaleTradingDays(staleDays);
        input.setMaxStaleTradingDays(policy.getMaxStaleTradingDays());
        input.setQualityTotalCount(qualityTotal);
        input.setCompleteRatioPct(completeRatio);
        input.setMinCompleteRatioPct(policy.getMinCompleteRatioPct());
        input.setConsecutiveTaskFailures(failures);
        input.setTaskFailureThreshold(policy.getTaskFailureThreshold());
        input.setAccountPresent(account != null);
        input.setAccountStatus(snapshot.getAccountStatus());
        input.setDailyReturnPct(snapshot.getDailyReturnPct());
        input.setMaxDailyLossPct(policy.getMaxDailyLossPct());
        input.setDrawdownPct(snapshot.getMaxDrawdownPct());
        input.setMaxDrawdownPct(policy.getMaxDrawdownPct());
        input.setConsecutiveLosses(snapshot.getConsecutiveLosses());
        input.setMaxConsecutiveLosses(policy.getMaxConsecutiveLosses());
        input.setStrategyState(strategyState);
        snapshot.setResult(engine.evaluate(input));
        return snapshot;
    }

    public QuantRiskGateResult evaluateBuyRequest(BuyRequest request) {
        if (request == null || request.getEmployeeId() == null) throw new BusinessException("买入风控请求缺少用户ID");
        EvaluationSnapshot snapshot = evaluate(request.getEmployeeId(), request.getStrategyScope(), request.getStrategyRefId(), request.isSyncAlerts());
        QuantRiskGateResult result = snapshot.getResult();
        QuantMonitorPolicyEntity policy = snapshot.getPolicy();
        if (policy == null || !Boolean.TRUE.equals(policy.getEnabledFlag())) return result;

        BigDecimal plannedBuyAmount = value(request.getPlannedBuyAmount());
        if (plannedBuyAmount.signum() <= 0) return result;
        BigDecimal totalEquity = positive(request.getTotalEquity(), positive(snapshot.getTotalEquity(), BigDecimal.ZERO));
        if (totalEquity.signum() <= 0) return result;
        BigDecimal availableCash = request.getAvailableCash() == null ? null : value(request.getAvailableCash());
        if (availableCash != null && plannedBuyAmount.compareTo(availableCash) > 0) {
            result.block("CASH_NOT_ENOUGH", "ACCOUNT", "WARNING", "计划买入" + money(plannedBuyAmount) + "元，可用现金仅" + money(availableCash) + "元");
        }
        BigDecimal maxTotalPct = positive(request.getMaxTotalPositionPct(), new BigDecimal("100"));
        BigDecimal maxSinglePct = positive(request.getMaxSinglePositionPct(), new BigDecimal("100"));
        BigDecimal totalAfter = value(request.getCurrentTotalPositionAmount()).add(plannedBuyAmount);
        BigDecimal singleAfter = value(request.getCurrentSecurityPositionAmount()).add(plannedBuyAmount);
        BigDecimal maxTotalAmount = totalEquity.multiply(maxTotalPct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal maxSingleAmount = totalEquity.multiply(maxSinglePct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        if (totalAfter.compareTo(maxTotalAmount) > 0) {
            result.block("TOTAL_POSITION_LIMIT", "ACCOUNT", "CRITICAL", "买入后总仓位约" + percent(totalAfter, totalEquity)
                    + "% ，超过总仓位上限" + maxTotalPct.stripTrailingZeros().toPlainString() + "%");
        }
        if (singleAfter.compareTo(maxSingleAmount) > 0) {
            result.block("SINGLE_POSITION_LIMIT", "ACCOUNT", "CRITICAL", "买入后单只仓位约" + percent(singleAfter, totalEquity)
                    + "% ，超过单只上限" + maxSinglePct.stripTrailingZeros().toPlainString() + "%");
        }
        applyIndustryPositionGate(request, result, plannedBuyAmount, totalEquity);
        BigDecimal maxDailyBuyPct = positive(policy.getMaxDailyBuyAmountPct(), new BigDecimal("20"));
        BigDecimal todayAfter = value(request.getTodayBuyAmount()).add(plannedBuyAmount);
        BigDecimal maxDailyBuyAmount = totalEquity.multiply(maxDailyBuyPct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        if (todayAfter.compareTo(maxDailyBuyAmount) > 0) {
            result.block("DAILY_BUY_LIMIT", "ACCOUNT", "WARNING", "当日累计新增买入约" + money(todayAfter)
                    + "元，超过单日买入额度" + maxDailyBuyPct.stripTrailingZeros().toPlainString() + "%");
        }
        BigDecimal plannedRiskAmount = value(request.getPlannedRiskAmount());
        BigDecimal riskBudgetPct = positive(request.getRiskBudgetPct(), BigDecimal.ONE);
        BigDecimal riskBudgetAmount = totalEquity.multiply(riskBudgetPct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        if (plannedRiskAmount.signum() > 0 && plannedRiskAmount.compareTo(riskBudgetAmount) > 0) {
            result.block("RISK_BUDGET_LIMIT", "ACCOUNT", "WARNING", "入场到止损的计划风险约" + money(plannedRiskAmount)
                    + "元，超过单笔风险预算" + riskBudgetPct.stripTrailingZeros().toPlainString() + "%");
        }
        return result;
    }

    private void applyIndustryPositionGate(BuyRequest request, QuantRiskGateResult result,
                                           BigDecimal plannedBuyAmount, BigDecimal totalEquity) {
        if (request == null || result == null || totalEquity == null || totalEquity.signum() <= 0) return;
        String industryName = trimToNull(request.getIndustryName());
        if (industryName == null && request.getSecurityId() != null) {
            QuantSecurityEntity security = securityDao.selectById(request.getSecurityId());
            industryName = security == null ? null : trimToNull(security.getIndustryName());
        }
        if (industryName == null) {
            result.getReasons().add(new QuantRiskGateResult.Reason("INDUSTRY_POSITION_UNAVAILABLE", "ACCOUNT",
                    "INFO", "标的行业归属缺失，本次无法计算行业仓位集中度；建议先在标的中心补齐行业/风格"));
            return;
        }
        BigDecimal currentIndustryAmount = request.getCurrentIndustryPositionAmount();
        if (currentIndustryAmount == null) {
            currentIndustryAmount = resolveCurrentIndustryPositionAmount(request.getEmployeeId(), industryName,
                    request.getSecurityId(), request.getCurrentSecurityPositionAmount());
        }
        BigDecimal maxIndustryPct = positive(request.getMaxIndustryPositionPct(), DEFAULT_MAX_INDUSTRY_POSITION_PCT);
        BigDecimal industryAfter = value(currentIndustryAmount).add(value(plannedBuyAmount));
        BigDecimal maxIndustryAmount = totalEquity.multiply(maxIndustryPct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        if (industryAfter.compareTo(maxIndustryAmount) > 0) {
            result.block("INDUSTRY_POSITION_LIMIT", "ACCOUNT", "WARNING", "买入后“" + industryName + "”行业仓位约"
                    + percent(industryAfter, totalEquity) + "% ，超过行业仓位上限"
                    + maxIndustryPct.stripTrailingZeros().toPlainString() + "%");
        }
    }

    private BigDecimal resolveCurrentIndustryPositionAmount(Long employeeId, String industryName,
                                                            Long currentSecurityId, BigDecimal currentSecurityAmount) {
        if (employeeId == null || industryName == null) return BigDecimal.ZERO;
        List<QuantPositionEntity> positions = quantPositionDao.selectList(new LambdaQueryWrapper<QuantPositionEntity>()
                .eq(QuantPositionEntity::getEmployeeId, employeeId)
                .eq(QuantPositionEntity::getDeletedFlag, false));
        if (positions.isEmpty()) return BigDecimal.ZERO;
        BigDecimal result = BigDecimal.ZERO;
        for (QuantPositionEntity position : positions) {
            if (position == null || position.getSecurityId() == null) continue;
            QuantSecurityEntity security = securityDao.selectById(position.getSecurityId());
            if (security == null || !industryName.equals(trimToNull(security.getIndustryName()))) continue;
            if (currentSecurityId != null && currentSecurityId.equals(position.getSecurityId())
                    && currentSecurityAmount != null) {
                result = result.add(value(currentSecurityAmount));
                continue;
            }
            BigDecimal latestClose = latestClose(position.getSecurityId());
            BigDecimal quantity = value(position.getQuantity());
            BigDecimal amount = latestClose != null && latestClose.signum() > 0 && quantity.signum() > 0
                    ? latestClose.multiply(quantity) : resolvePositionAmount(position);
            result = result.add(value(amount));
        }
        return result.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal latestClose(Long securityId) {
        QuantDailyQuoteEntity quote = dailyQuoteDao.selectOne(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, securityId)
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                .last("LIMIT 1"));
        return quote == null ? null : quote.getClosePrice();
    }

    private BigDecimal resolvePositionAmount(QuantPositionEntity position) {
        if (position == null) return BigDecimal.ZERO;
        if (position.getPositionAmount() != null && position.getPositionAmount().signum() > 0) return position.getPositionAmount();
        return value(position.getQuantity()).multiply(value(position.getCostPrice()));
    }
    private BigDecimal positive(BigDecimal value, BigDecimal fallback) {
        return value == null || value.signum() <= 0 ? fallback : value;
    }

    private String money(BigDecimal value) {
        return value(value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private String percent(BigDecimal numerator, BigDecimal denominator) {
        if (denominator == null || denominator.signum() == 0) return "0";
        return numerator.multiply(new BigDecimal("100")).divide(denominator, 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
    private void fillAccountSnapshot(EvaluationSnapshot snapshot, QuantPaperAccountEntity account) {
        snapshot.setAccountPresent(true);
        snapshot.setAccountId(account.getAccountId());
        snapshot.setAccountName(account.getAccountName());
        snapshot.setAccountStatus(account.getAccountStatus());
        snapshot.setTotalEquity(value(account.getTotalEquity()));
        List<QuantPaperNavEntity> nav = paperNavDao.selectList(new LambdaQueryWrapper<QuantPaperNavEntity>()
                .eq(QuantPaperNavEntity::getAccountId, account.getAccountId())
                .orderByAsc(QuantPaperNavEntity::getTradeDate).orderByAsc(QuantPaperNavEntity::getNavId));
        if (nav.size() >= 2) {
            BigDecimal previous = value(nav.get(nav.size() - 2).getTotalEquity());
            BigDecimal current = value(nav.get(nav.size() - 1).getTotalEquity());
            if (previous.signum() > 0) snapshot.setDailyReturnPct(current.divide(previous, 8, RoundingMode.HALF_UP)
                    .subtract(BigDecimal.ONE).multiply(new BigDecimal("100")).setScale(2, RoundingMode.HALF_UP));
        }
        BigDecimal peak = BigDecimal.ZERO;
        BigDecimal maxDrawdown = BigDecimal.ZERO;
        for (QuantPaperNavEntity point : nav) {
            BigDecimal equity = value(point.getTotalEquity());
            if (equity.compareTo(peak) > 0) peak = equity;
            if (peak.signum() > 0) {
                BigDecimal drawdown = BigDecimal.ONE.subtract(equity.divide(peak, 8, RoundingMode.HALF_UP))
                        .multiply(new BigDecimal("100"));
                if (drawdown.compareTo(maxDrawdown) > 0) maxDrawdown = drawdown;
            }
        }
        snapshot.setMaxDrawdownPct(maxDrawdown.setScale(2, RoundingMode.HALF_UP));
        if (!nav.isEmpty()) {
            QuantPaperNavEntity latest = nav.get(nav.size() - 1);
            if (value(latest.getTotalEquity()).signum() > 0) snapshot.setTotalPositionPct(value(latest.getMarketValue())
                    .multiply(new BigDecimal("100")).divide(latest.getTotalEquity(), 2, RoundingMode.HALF_UP));
        }
        List<QuantPaperFillEntity> sells = paperFillDao.selectList(new LambdaQueryWrapper<QuantPaperFillEntity>()
                .eq(QuantPaperFillEntity::getAccountId, account.getAccountId())
                .eq(QuantPaperFillEntity::getSide, "SELL")
                .orderByDesc(QuantPaperFillEntity::getTradeDate).orderByDesc(QuantPaperFillEntity::getFillId));
        int losses = 0;
        for (QuantPaperFillEntity sell : sells) {
            if (value(sell.getRealizedProfit()).signum() >= 0) break;
            losses++;
        }
        snapshot.setConsecutiveLosses(losses);
        List<LocalDate> tradingDates = tradeCalendarDao.selectTradingDates();
        LocalDate endDate = nav.isEmpty() ? snapshot.getLatestQuoteDate() : nav.get(nav.size() - 1).getTradeDate();
        List<QuantPaperOrderEntity> orders = paperOrderDao.selectList(new LambdaQueryWrapper<QuantPaperOrderEntity>()
                .eq(QuantPaperOrderEntity::getAccountId, account.getAccountId())
                .orderByAsc(QuantPaperOrderEntity::getOrderDate).orderByAsc(QuantPaperOrderEntity::getOrderId));
        snapshot.setDrift20(buildDrift(20, endDate, tradingDates, nav, orders, sells));
        snapshot.setDrift60(buildDrift(60, endDate, tradingDates, nav, orders, sells));
    }

    private DriftMetrics buildDrift(int window, LocalDate endDate, List<LocalDate> tradingDates,
                                    List<QuantPaperNavEntity> nav, List<QuantPaperOrderEntity> orders,
                                    List<QuantPaperFillEntity> sells) {
        DriftMetrics metrics = new DriftMetrics();
        metrics.setWindowTradingDays(window);
        metrics.setEndDate(endDate);
        if (endDate == null) return metrics;
        List<LocalDate> availableDates = tradingDates.stream().filter(date -> !date.isAfter(endDate)).collect(Collectors.toList());
        LocalDate startDate = availableDates.isEmpty() ? endDate.minusDays(window * 2L)
                : availableDates.get(Math.max(0, availableDates.size() - window));
        metrics.setStartDate(startDate);
        List<QuantPaperOrderEntity> periodOrders = orders.stream()
                .filter(order -> order.getOrderDate() != null && !order.getOrderDate().isBefore(startDate) && !order.getOrderDate().isAfter(endDate))
                .collect(Collectors.toList());
        metrics.setOrderCount(periodOrders.size());
        metrics.setFilledOrderCount((int) periodOrders.stream().filter(order -> "FILLED".equals(order.getOrderStatus())
                || "PARTIAL".equals(order.getOrderStatus())).count());
        metrics.setFillRatePct(percent(metrics.getFilledOrderCount(), metrics.getOrderCount()));
        List<QuantPaperFillEntity> periodSells = sells.stream()
                .filter(fill -> fill.getTradeDate() != null && !fill.getTradeDate().isBefore(startDate) && !fill.getTradeDate().isAfter(endDate))
                .collect(Collectors.toList());
        metrics.setCompletedSellCount(periodSells.size());
        int wins = (int) periodSells.stream().filter(fill -> value(fill.getRealizedProfit()).signum() > 0).count();
        metrics.setSellWinRatePct(percent(wins, periodSells.size()));
        BigDecimal profit = periodSells.stream().map(QuantPaperFillEntity::getRealizedProfit).map(this::value)
                .filter(value -> value.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal loss = periodSells.stream().map(QuantPaperFillEntity::getRealizedProfit).map(this::value)
                .filter(value -> value.signum() < 0).map(BigDecimal::abs).reduce(BigDecimal.ZERO, BigDecimal::add);
        metrics.setProfitLossRatio(loss.signum() == 0 ? null : profit.divide(loss, 2, RoundingMode.HALF_UP));
        List<QuantPaperNavEntity> periodNav = nav.stream().filter(point -> point.getTradeDate() != null
                && !point.getTradeDate().isBefore(startDate) && !point.getTradeDate().isAfter(endDate)).collect(Collectors.toList());
        if (periodNav.size() >= 2) {
            BigDecimal first = value(periodNav.get(0).getTotalEquity());
            BigDecimal last = value(periodNav.get(periodNav.size() - 1).getTotalEquity());
            if (first.signum() > 0) metrics.setReturnPct(last.divide(first, 8, RoundingMode.HALF_UP)
                    .subtract(BigDecimal.ONE).multiply(new BigDecimal("100")).setScale(2, RoundingMode.HALF_UP));
        }
        BigDecimal peak = BigDecimal.ZERO;
        BigDecimal maxDrawdown = BigDecimal.ZERO;
        for (QuantPaperNavEntity point : periodNav) {
            BigDecimal equity = value(point.getTotalEquity());
            if (equity.compareTo(peak) > 0) peak = equity;
            if (peak.signum() > 0) maxDrawdown = maxDrawdown.max(BigDecimal.ONE.subtract(equity.divide(peak, 8, RoundingMode.HALF_UP))
                    .multiply(new BigDecimal("100")));
        }
        metrics.setMaxDrawdownPct(maxDrawdown.setScale(2, RoundingMode.HALF_UP));
        return metrics;
    }

    private BigDecimal percent(int numerator, int denominator) {
        return denominator == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(numerator).multiply(new BigDecimal("100"))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private void syncAlerts(Long employeeId, QuantRiskGateResult result) {
        LocalDateTime now = LocalDateTime.now();
        Set<String> activeCodes = new HashSet<>();
        for (QuantRiskGateResult.Reason reason : result.getReasons()) {
            String eventCode = "GATE_" + reason.getCode();
            activeCodes.add(eventCode);
            QuantAlertEventEntity alert = alertDao.selectOne(new LambdaQueryWrapper<QuantAlertEventEntity>()
                    .eq(QuantAlertEventEntity::getEmployeeId, employeeId)
                    .eq(QuantAlertEventEntity::getEventCode, eventCode)
                    .in(QuantAlertEventEntity::getAlertStatus, "OPEN", "ACKNOWLEDGED")
                    .orderByDesc(QuantAlertEventEntity::getAlertId).last("LIMIT 1"));
            if (alert == null) {
                alert = new QuantAlertEventEntity();
                alert.setEmployeeId(employeeId);
                alert.setEventCode(eventCode);
                alert.setAlertType(reason.getType());
                alert.setSeverity(reason.getSeverity());
                alert.setAlertStatus("OPEN");
                alert.setTitle("统一买入门禁：" + reason.getMessage());
                alert.setContent(reason.getMessage());
                alert.setOccurrenceCount(1);
                alert.setFirstOccurrenceTime(now);
                alert.setLastOccurrenceTime(now);
                alert.setCreateTime(now);
                alert.setUpdateTime(now);
                alertDao.insert(alert);
                auditAlert(employeeId, "ALERT_OPEN", alert, null, "统一买入门禁自动产生告警");
            } else {
                alert.setContent(reason.getMessage());
                alert.setOccurrenceCount((alert.getOccurrenceCount() == null ? 0 : alert.getOccurrenceCount()) + 1);
                alert.setLastOccurrenceTime(now);
                alert.setUpdateTime(now);
                alertDao.updateById(alert);
            }
        }
        List<QuantAlertEventEntity> existing = alertDao.selectList(new LambdaQueryWrapper<QuantAlertEventEntity>()
                .eq(QuantAlertEventEntity::getEmployeeId, employeeId)
                .likeRight(QuantAlertEventEntity::getEventCode, "GATE_")
                .in(QuantAlertEventEntity::getAlertStatus, "OPEN", "ACKNOWLEDGED"));
        for (QuantAlertEventEntity alert : existing) {
            if (activeCodes.contains(alert.getEventCode())) continue;
            String before = JSON.toJSONString(alert);
            alert.setAlertStatus("RESOLVED");
            alert.setResolvedTime(now);
            alert.setUpdateTime(now);
            alertDao.updateById(alert);
            auditAlert(employeeId, "ALERT_AUTO_RESOLVE", alert, before, "门禁条件恢复，系统自动关闭告警");
        }
    }

    private void auditAlert(Long employeeId, String operation, QuantAlertEventEntity alert,
                            String before, String reason) {
        QuantMonitorAuditEntity audit = new QuantMonitorAuditEntity();
        audit.setEmployeeId(employeeId);
        audit.setOperationType(operation);
        audit.setTargetType("ALERT");
        audit.setTargetId(alert.getAlertId());
        audit.setBeforeValue(before);
        audit.setAfterValue(JSON.toJSONString(alert));
        audit.setOperationReason(reason);
        audit.setOperatorId(employeeId);
        audit.setCreateTime(LocalDateTime.now());
        auditDao.insert(audit);
    }

    private BigDecimal value(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }

    @Data
    public static class BuyRequest {
        private Long employeeId;
        private Long securityId;
        private String strategyScope;
        private Long strategyRefId;
        private BigDecimal plannedBuyAmount = BigDecimal.ZERO;
        private BigDecimal plannedRiskAmount = BigDecimal.ZERO;
        private BigDecimal currentTotalPositionAmount = BigDecimal.ZERO;
        private BigDecimal currentSecurityPositionAmount = BigDecimal.ZERO;
        private BigDecimal currentIndustryPositionAmount;
        private BigDecimal totalEquity;
        private BigDecimal availableCash;
        private BigDecimal maxTotalPositionPct;
        private BigDecimal maxSinglePositionPct;
        private BigDecimal maxIndustryPositionPct;
        private String industryName;
        private BigDecimal riskBudgetPct;
        private BigDecimal todayBuyAmount = BigDecimal.ZERO;
        private boolean syncAlerts = true;
    }

    @Data
    public static class EvaluationSnapshot {
        private QuantRiskGateResult result;
        private QuantMonitorPolicyEntity policy;
        private LocalDate expectedTradeDate;
        private LocalDate latestQuoteDate;
        private int staleTradingDays;
        private int qualityTotalCount;
        private int completeCount;
        private BigDecimal completeRatioPct = BigDecimal.ZERO;
        private String latestTaskStatus;
        private String latestTaskMessage;
        private LocalDateTime latestTaskTime;
        private int consecutiveTaskFailures;
        private boolean accountPresent;
        private Long accountId;
        private String accountName;
        private String accountStatus = "ACTIVE";
        private BigDecimal totalEquity = BigDecimal.ZERO;
        private BigDecimal dailyReturnPct = BigDecimal.ZERO;
        private BigDecimal maxDrawdownPct = BigDecimal.ZERO;
        private int consecutiveLosses;
        private BigDecimal totalPositionPct = BigDecimal.ZERO;
        private DriftMetrics drift20 = new DriftMetrics();
        private DriftMetrics drift60 = new DriftMetrics();
    }

    @Data
    public static class DriftMetrics {
        private int windowTradingDays;
        private LocalDate startDate;
        private LocalDate endDate;
        private int orderCount;
        private int filledOrderCount;
        private BigDecimal fillRatePct = BigDecimal.ZERO;
        private int completedSellCount;
        private BigDecimal sellWinRatePct = BigDecimal.ZERO;
        private BigDecimal profitLossRatio;
        private BigDecimal returnPct = BigDecimal.ZERO;
        private BigDecimal maxDrawdownPct = BigDecimal.ZERO;
    }
}
