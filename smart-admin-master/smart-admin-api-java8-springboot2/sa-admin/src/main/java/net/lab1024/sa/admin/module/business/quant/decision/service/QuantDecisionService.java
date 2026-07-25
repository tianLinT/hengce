package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioSettingDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPositionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioSettingEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPositionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.DecisionAnalyzeForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioSettingSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PositionSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestTradeVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioOverviewVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioSettingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PositionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 持仓、个股决策与回测业务实现。
 *
 * <p>组合技术因子、实际持仓和账户风控配置，计算人工交易参考、仓位建议和历史回测结果；
 * 本服务不连接券商交易接口。</p>
 */
@Service
public class QuantDecisionService {

    private static final String ADJUST_FORWARD = "forward";
    private static final BigDecimal DEFAULT_CAPITAL = new BigDecimal("100000");
    private static final BigDecimal DEFAULT_TOTAL_POSITION_PCT = new BigDecimal("70");
    private static final BigDecimal DEFAULT_SINGLE_POSITION_PCT = new BigDecimal("10");
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    @Resource
    private QuantPositionDao quantPositionDao;
    @Resource
    private QuantPortfolioSettingDao quantPortfolioSettingDao;
    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;
    @Resource
    private QuantMarketService marketService;
    @Resource
    private QuantDecisionEngine decisionEngine;

    public ResponseDTO<PortfolioOverviewVO> getOverview(boolean forceRefresh) {
        Long employeeId = currentEmployeeId();
        QuantPortfolioSettingEntity setting = getOrCreateSetting(employeeId);
        List<QuantPositionEntity> positions = listOwnedPositions(employeeId);
        PortfolioOverviewVO overview = new PortfolioOverviewVO();
        overview.setSetting(SmartBeanUtil.copy(setting, PortfolioSettingVO.class));
        if (positions.isEmpty()) {
            fillOverviewTotals(overview, BigDecimal.ZERO, BigDecimal.ZERO);
            return ResponseDTO.ok(overview);
        }

        List<Long> securityIds = positions.stream().map(QuantPositionEntity::getSecurityId).collect(Collectors.toList());
        Map<Long, QuantSecurityEntity> securityMap = marketService.getSecurities(securityIds).stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, Function.identity(), (a, b) -> a));
        Map<Long, RealtimeQuoteVO> quoteMap = loadRealtimeQuoteMap(new ArrayList<>(securityMap.values()), forceRefresh);

        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal totalMarketValue = BigDecimal.ZERO;
        for (QuantPositionEntity position : positions) {
            QuantSecurityEntity security = securityMap.get(position.getSecurityId());
            PositionVO vo = SmartBeanUtil.copy(position, PositionVO.class);
            if (security != null) {
                vo.setSymbol(security.getSymbol());
                vo.setSecurityName(security.getSecurityName());
                vo.setSecurityType(security.getSecurityType());
                vo.setMarket(security.getMarket());
            }
            BigDecimal cost = resolvePositionAmount(position);
            RealtimeQuoteVO realtime = quoteMap.get(position.getSecurityId());
            BigDecimal currentPrice = realtime == null ? latestClose(position.getSecurityId()) : realtime.getLastPrice();
            BigDecimal marketValue = currentPrice == null ? cost : currentPrice.multiply(position.getQuantity());
            vo.setPositionAmount(money(cost));
            vo.setCurrentPrice(price(currentPrice));
            vo.setMarketValue(money(marketValue));
            vo.setProfitAmount(money(marketValue.subtract(cost)));
            vo.setProfitPct(percentRatio(marketValue.subtract(cost), cost));
            vo.setPositionPct(percentRatio(marketValue, setting.getTotalCapital()));
            vo.setQuoteTime(realtime == null ? null : realtime.getQuoteTime());
            vo.setDelayedFlag(realtime == null || Boolean.TRUE.equals(realtime.getDelayedFlag()));
            overview.getPositions().add(vo);
            totalCost = totalCost.add(cost);
            totalMarketValue = totalMarketValue.add(marketValue);
        }
        fillOverviewTotals(overview, totalCost, totalMarketValue);
        return ResponseDTO.ok(overview);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> savePosition(PositionSaveForm form) {
        Long employeeId = currentEmployeeId();
        marketService.getSecurity(form.getSecurityId());
        QuantPositionEntity entity;
        if (form.getPositionId() == null) {
            Long count = quantPositionDao.selectCount(new LambdaQueryWrapper<QuantPositionEntity>()
                    .eq(QuantPositionEntity::getEmployeeId, employeeId)
                    .eq(QuantPositionEntity::getSecurityId, form.getSecurityId())
                    .eq(QuantPositionEntity::getDeletedFlag, false));
            if (count > 0) {
                return ResponseDTO.userErrorParam("该股票或基金已有持仓，请直接编辑原持仓");
            }
            entity = new QuantPositionEntity();
            entity.setEmployeeId(employeeId);
            entity.setDeletedFlag(false);
        } else {
            entity = getOwnedPosition(form.getPositionId(), employeeId);
            Long count = quantPositionDao.selectCount(new LambdaQueryWrapper<QuantPositionEntity>()
                    .eq(QuantPositionEntity::getEmployeeId, employeeId)
                    .eq(QuantPositionEntity::getSecurityId, form.getSecurityId())
                    .eq(QuantPositionEntity::getDeletedFlag, false)
                    .ne(QuantPositionEntity::getPositionId, form.getPositionId()));
            if (count > 0) {
                return ResponseDTO.userErrorParam("该股票或基金已有另一条持仓记录");
            }
        }
        entity.setSecurityId(form.getSecurityId());
        entity.setQuantity(form.getQuantity());
        entity.setAvailableQuantity(form.getAvailableQuantity() == null ? form.getQuantity() : form.getAvailableQuantity());
        if (entity.getAvailableQuantity().compareTo(entity.getQuantity()) > 0) {
            return ResponseDTO.userErrorParam("可用数量不能大于持仓数量");
        }
        entity.setCostPrice(form.getCostPrice());
        entity.setPositionAmount(form.getPositionAmount() == null
                ? money(form.getQuantity().multiply(form.getCostPrice())) : money(form.getPositionAmount()));
        entity.setFirstBuyDate(form.getFirstBuyDate());
        entity.setRemark(form.getRemark());
        if (entity.getPositionId() == null) {
            quantPositionDao.insert(entity);
        } else {
            quantPositionDao.updateById(entity);
        }
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> deletePosition(Long positionId) {
        QuantPositionEntity entity = getOwnedPosition(positionId, currentEmployeeId());
        entity.setDeletedFlag(true);
        quantPositionDao.updateById(entity);
        return ResponseDTO.ok();
    }

    public ResponseDTO<PortfolioSettingVO> getSetting() {
        return ResponseDTO.ok(SmartBeanUtil.copy(getOrCreateSetting(currentEmployeeId()), PortfolioSettingVO.class));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> saveSetting(PortfolioSettingSaveForm form) {
        if (form.getMaxSinglePositionPct().compareTo(form.getMaxTotalPositionPct()) > 0) {
            return ResponseDTO.userErrorParam("单只仓位上限不能大于总仓位上限");
        }
        QuantPortfolioSettingEntity entity = getOrCreateSetting(currentEmployeeId());
        entity.setTotalCapital(form.getTotalCapital());
        entity.setMaxTotalPositionPct(form.getMaxTotalPositionPct());
        entity.setMaxSinglePositionPct(form.getMaxSinglePositionPct());
        entity.setRiskProfile(form.getRiskProfile());
        quantPortfolioSettingDao.updateById(entity);
        return ResponseDTO.ok();
    }

    public ResponseDTO<StockDecisionVO> analyze(DecisionAnalyzeForm form) {
        Long employeeId = currentEmployeeId();
        QuantSecurityEntity security = marketService.getSecurity(form.getSecurityId());
        List<QuantDailyQuoteEntity> quotes = loadDailyQuotes(form.getSecurityId());
        StockDecisionVO result = baseDecision(security);
        if (quotes.size() < 60) {
            result.setDataSufficient(false);
            result.setAction("WAIT");
            result.setActionLabel("数据不足，暂时观望");
            result.setDataNote("至少需要60个交易日的前复权日K数据，请先同步该标的日K");
            return ResponseDTO.ok(result);
        }

        QuantDecisionEngine.Metrics metrics = decisionEngine.evaluate(quotes, quotes.size() - 1);
        if (!metrics.isSufficient()) {
            result.setDataSufficient(false);
            result.setAction("WAIT");
            result.setActionLabel("数据不足，暂时观望");
            result.setDataNote("最近日K存在空值或无效价格，请重新同步该标的前复权日K");
            return ResponseDTO.ok(result);
        }
        QuantPositionEntity position = findPosition(employeeId, form.getSecurityId());
        QuantPortfolioSettingEntity setting = getOrCreateSetting(employeeId);
        BigDecimal currentPrice = resolveCurrentPrice(security, quotes, Boolean.TRUE.equals(form.getForceRefresh()));
        populateDecision(result, security, quotes.get(quotes.size() - 1).getTradeDate(), metrics, position, setting, currentPrice);
        return ResponseDTO.ok(result);
    }

    public ResponseDTO<BacktestResultVO> backtest(BacktestForm form) {
        QuantSecurityEntity security = marketService.getSecurity(form.getSecurityId());
        List<QuantDailyQuoteEntity> quotes = loadDailyQuotes(form.getSecurityId());
        if (quotes.size() < 61) {
            return ResponseDTO.userErrorParam("回测至少需要61个交易日的前复权日K数据");
        }
        LocalDate requestedStart = form.getStartDate();
        LocalDate requestedEnd = form.getEndDate();
        if (requestedStart != null && requestedEnd != null && requestedStart.isAfter(requestedEnd)) {
            return ResponseDTO.userErrorParam("开始日期不能晚于结束日期");
        }
        int startIndex = findStartIndex(quotes, requestedStart);
        startIndex = Math.max(60, startIndex);
        if (requestedStart == null) {
            startIndex = Math.max(60, quotes.size() - 250);
        }
        int endIndex = findEndIndex(quotes, requestedEnd);
        if (startIndex > endIndex) {
            return ResponseDTO.userErrorParam("所选日期范围内没有足够的行情数据");
        }
        return ResponseDTO.ok(runBacktest(security, quotes, startIndex, endIndex, form));
    }

    private BacktestResultVO runBacktest(QuantSecurityEntity security, List<QuantDailyQuoteEntity> quotes,
                                         int startIndex, int endIndex, BacktestForm form) {
        BacktestResultVO result = new BacktestResultVO();
        result.setSecurityId(security.getSecurityId());
        result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName());
        result.setStartDate(quotes.get(startIndex).getTradeDate());
        result.setEndDate(quotes.get(endIndex).getTradeDate());
        result.setInitialCapital(money(form.getInitialCapital()));
        result.setStrategyDescription("前一交易日综合评分>=75时下一交易日开盘买入，评分<45、ATR止损或4ATR止盈时退出；含佣金、印花税和滑点");

        BigDecimal cash = form.getInitialCapital();
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal buyPrice = null;
        BigDecimal buyCost = null;
        BigDecimal stopLoss = null;
        BigDecimal targetPrice = null;
        BacktestTradeVO openTrade = null;
        BigDecimal benchmarkBase = validClose(quotes.get(startIndex));
        BigDecimal peakEquity = form.getInitialCapital();
        BigDecimal maxDrawdown = BigDecimal.ZERO;
        int wins = 0;

        for (int i = startIndex; i <= endIndex; i++) {
            QuantDailyQuoteEntity today = quotes.get(i);
            QuantDecisionEngine.Metrics signal = decisionEngine.evaluate(quotes, i - 1);
            BigDecimal open = today.getOpenPrice() == null ? today.getClosePrice() : today.getOpenPrice();
            boolean exitedToday = false;
            if (quantity.signum() > 0) {
                String exitReason = null;
                BigDecimal rawSellPrice = null;
                if (today.getLowPrice() != null && stopLoss != null && today.getLowPrice().compareTo(stopLoss) <= 0) {
                    rawSellPrice = stopLoss;
                    exitReason = "ATR止损";
                } else if (today.getHighPrice() != null && targetPrice != null && today.getHighPrice().compareTo(targetPrice) >= 0) {
                    rawSellPrice = targetPrice;
                    exitReason = "ATR止盈";
                } else if (signal.isSufficient() && signal.getScore() < 45) {
                    rawSellPrice = open;
                    exitReason = "评分转弱";
                }
                if (rawSellPrice != null) {
                    BigDecimal sellPrice = rawSellPrice.multiply(BigDecimal.ONE.subtract(form.getSlippageRate()));
                    BigDecimal gross = sellPrice.multiply(quantity);
                    BigDecimal sellFee = gross.multiply(sellFeeRate(form, security.getSecurityType()));
                    cash = cash.add(gross.subtract(sellFee));
                    BigDecimal profit = gross.subtract(sellFee).subtract(buyCost);
                    openTrade.setSellDate(today.getTradeDate());
                    openTrade.setSellPrice(price(sellPrice));
                    openTrade.setProfitAmount(money(profit));
                    openTrade.setReturnPct(percentRatio(profit, buyCost));
                    openTrade.setExitReason(exitReason);
                    result.getTrades().add(openTrade);
                    if (profit.signum() > 0) wins++;
                    quantity = BigDecimal.ZERO;
                    buyPrice = null;
                    buyCost = null;
                    stopLoss = null;
                    targetPrice = null;
                    openTrade = null;
                    exitedToday = true;
                }
            }
            if (!exitedToday && quantity.signum() == 0 && signal.isSufficient() && signal.getScore() >= 75 && open != null && open.signum() > 0) {
                buyPrice = open.multiply(BigDecimal.ONE.add(form.getSlippageRate()));
                BigDecimal unitCost = buyPrice.multiply(BigDecimal.ONE.add(form.getCommissionRate()));
                quantity = lotQuantity(cash, unitCost, security.getSecurityType());
                if (quantity.signum() > 0) {
                    BigDecimal amount = buyPrice.multiply(quantity);
                    BigDecimal fee = amount.multiply(form.getCommissionRate());
                    buyCost = amount.add(fee);
                    cash = cash.subtract(buyCost);
                    BigDecimal atr = signal.getAtr14() == null ? buyPrice.multiply(new BigDecimal("0.03")) : signal.getAtr14();
                    stopLoss = buyPrice.subtract(atr.multiply(new BigDecimal("2"))).max(buyPrice.multiply(new BigDecimal("0.85")));
                    targetPrice = buyPrice.add(atr.multiply(new BigDecimal("4")));
                    openTrade = new BacktestTradeVO();
                    openTrade.setBuyDate(today.getTradeDate());
                    openTrade.setBuyPrice(price(buyPrice));
                    openTrade.setQuantity(quantity);
                }
            }

            BigDecimal close = validClose(today);
            BigDecimal equity = cash.add(close.multiply(quantity));
            peakEquity = peakEquity.max(equity);
            BigDecimal drawdown = equity.subtract(peakEquity).divide(peakEquity, 8, RoundingMode.HALF_UP);
            maxDrawdown = maxDrawdown.min(drawdown);
            BigDecimal benchmark = benchmarkBase.signum() == 0 ? form.getInitialCapital()
                    : form.getInitialCapital().multiply(close).divide(benchmarkBase, 8, RoundingMode.HALF_UP);
            result.getEquityCurve().add(new BacktestPointVO(today.getTradeDate(), money(equity), money(benchmark)));
        }

        if (quantity.signum() > 0) {
            QuantDailyQuoteEntity last = quotes.get(endIndex);
            BigDecimal sellPrice = validClose(last).multiply(BigDecimal.ONE.subtract(form.getSlippageRate()));
            BigDecimal gross = sellPrice.multiply(quantity);
            BigDecimal sellFee = gross.multiply(sellFeeRate(form, security.getSecurityType()));
            cash = cash.add(gross.subtract(sellFee));
            BigDecimal profit = gross.subtract(sellFee).subtract(buyCost);
            openTrade.setSellDate(last.getTradeDate());
            openTrade.setSellPrice(price(sellPrice));
            openTrade.setProfitAmount(money(profit));
            openTrade.setReturnPct(percentRatio(profit, buyCost));
            openTrade.setExitReason("回测结束平仓");
            result.getTrades().add(openTrade);
            if (profit.signum() > 0) wins++;
            result.getEquityCurve().get(result.getEquityCurve().size() - 1).setStrategyEquity(money(cash));
        }

        result.setFinalEquity(money(cash));
        result.setTotalReturnPct(percentRatio(cash.subtract(form.getInitialCapital()), form.getInitialCapital()));
        result.setTradingDays(endIndex - startIndex + 1);
        result.setTradeCount(result.getTrades().size());
        result.setWinRatePct(result.getTrades().isEmpty() ? BigDecimal.ZERO
                : BigDecimal.valueOf(wins).multiply(ONE_HUNDRED).divide(BigDecimal.valueOf(result.getTrades().size()), 2, RoundingMode.HALF_UP));
        result.setMaxDrawdownPct(maxDrawdown.multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP));
        BigDecimal lastClose = validClose(quotes.get(endIndex));
        result.setBenchmarkReturnPct(percentRatio(lastClose.subtract(benchmarkBase), benchmarkBase));
        long calendarDays = Math.max(1, ChronoUnit.DAYS.between(result.getStartDate(), result.getEndDate()));
        double annualized = Math.pow(cash.divide(form.getInitialCapital(), 10, RoundingMode.HALF_UP).doubleValue(), 365.0 / calendarDays) - 1;
        result.setAnnualizedReturnPct(BigDecimal.valueOf(annualized * 100).setScale(2, RoundingMode.HALF_UP));
        return result;
    }

    private void populateDecision(StockDecisionVO result, QuantSecurityEntity security, LocalDate quoteDate,
                                  QuantDecisionEngine.Metrics metrics, QuantPositionEntity position,
                                  QuantPortfolioSettingEntity setting, BigDecimal currentPrice) {
        result.setQuoteDate(quoteDate);
        result.setAnalyzedTime(LocalDateTime.now());
        result.setCurrentPrice(price(currentPrice));
        result.setDataSufficient(metrics.isSufficient());
        result.setDataNote("基于前复权日K的5-20个交易日波段研究，不构成投资建议");
        result.setTotalScore(metrics.getScore());
        result.setFactors(metrics.getFactors());
        result.setHorizon("5-20个交易日");
        boolean held = position != null;
        result.setHeldFlag(held);
        BigDecimal positionPct = BigDecimal.ZERO;
        if (held) {
            result.setQuantity(position.getQuantity());
            result.setCostPrice(position.getCostPrice());
            result.setHoldingProfitPct(percentRatio(currentPrice.subtract(position.getCostPrice()), position.getCostPrice()));
            positionPct = percentRatio(currentPrice.multiply(position.getQuantity()), setting.getTotalCapital());
            result.setPositionPct(positionPct);
        }
        String action = resolveAction(metrics.getScore(), held, positionPct, setting.getMaxSinglePositionPct());
        result.setAction(action);
        result.setActionLabel(actionLabel(action));
        result.setConfidence(resolveConfidence(metrics.getScore()));
        BigDecimal atr = metrics.getAtr14() == null ? currentPrice.multiply(new BigDecimal("0.03")) : metrics.getAtr14();
        result.setEntryLow(price(currentPrice.subtract(atr.multiply(new BigDecimal("0.50")))));
        result.setEntryHigh(price(currentPrice.add(atr.multiply(new BigDecimal("0.25")))));
        result.setStopLoss(price(currentPrice.subtract(atr.multiply(new BigDecimal("2"))).max(currentPrice.multiply(new BigDecimal("0.85")))));
        result.setTargetPrice1(price(currentPrice.add(atr.multiply(new BigDecimal("2")))));
        result.setTargetPrice2(price(currentPrice.add(atr.multiply(new BigDecimal("4")))));
        result.setRecommendedPositionPct(recommendedPositionPct(metrics.getScore(), setting));

        result.getReasons().add("综合评分" + metrics.getScore() + "分，当前结论为“" + result.getActionLabel() + "”");
        result.getReasons().add("趋势得分" + factorScore(metrics, "TREND") + "/30，动量得分" + factorScore(metrics, "MOMENTUM") + "/20");
        if (held) {
            result.getReasons().add("已纳入当前持仓成本、盈亏和单只仓位上限进行判断");
        } else {
            result.getReasons().add("当前未录入持仓，建议仓位为账户总资金比例，不代表必须买入");
        }
        if (metrics.getRsi14() != null && metrics.getRsi14().compareTo(new BigDecimal("70")) > 0) {
            result.getRisks().add("RSI14超过70，短线存在过热和回撤风险");
        }
        if (metrics.getMa60() != null && currentPrice.compareTo(metrics.getMa60()) < 0) {
            result.getRisks().add("当前价格位于MA60下方，中期趋势仍偏弱");
        }
        BigDecimal atrPct = metrics.getAtr14() == null ? BigDecimal.ZERO : metrics.getAtr14().divide(currentPrice, 8, RoundingMode.HALF_UP);
        if (atrPct.compareTo(new BigDecimal("0.04")) > 0) {
            result.getRisks().add("ATR波动率超过4%，止损距离和单日波动较大");
        }
        if (result.getRisks().isEmpty()) {
            result.getRisks().add("模型只使用量价数据，未计入突发公告、政策、停牌和流动性冲击");
        }
    }

    public String resolveAction(int score, boolean held, BigDecimal positionPct, BigDecimal maxSinglePositionPct) {
        if (held) {
            if (score >= 75) {
                return positionPct != null && maxSinglePositionPct != null && positionPct.compareTo(maxSinglePositionPct) >= 0 ? "HOLD" : "ADD";
            }
            if (score >= 60) return "HOLD";
            if (score >= 45) return "REDUCE";
            return "SELL";
        }
        if (score >= 75) return "BUY";
        return "WAIT";
    }

    private String actionLabel(String action) {
        switch (action) {
            case "BUY": return "可以买入";
            case "ADD": return "可以加仓";
            case "HOLD": return "继续持有";
            case "REDUCE": return "建议减仓";
            case "SELL": return "建议卖出";
            default: return "暂时观望";
        }
    }

    private BigDecimal recommendedPositionPct(int score, QuantPortfolioSettingEntity setting) {
        if (score < 60) return BigDecimal.ZERO;
        BigDecimal scoreFactor = score >= 80 ? BigDecimal.ONE : score >= 70 ? new BigDecimal("0.8") : new BigDecimal("0.5");
        BigDecimal riskFactor = "CONSERVATIVE".equals(setting.getRiskProfile()) ? new BigDecimal("0.6")
                : "AGGRESSIVE".equals(setting.getRiskProfile()) ? BigDecimal.ONE : new BigDecimal("0.8");
        return setting.getMaxSinglePositionPct().multiply(scoreFactor).multiply(riskFactor).setScale(2, RoundingMode.HALF_UP);
    }

    private String resolveConfidence(int score) {
        if (score >= 80 || score < 35) return "高";
        if (score >= 70 || score < 45) return "中";
        return "低";
    }

    private int factorScore(QuantDecisionEngine.Metrics metrics, String code) {
        return metrics.getFactors().stream().filter(item -> code.equals(item.getFactorCode()))
                .map(item -> item.getScore()).findFirst().orElse(0);
    }

    private StockDecisionVO baseDecision(QuantSecurityEntity security) {
        StockDecisionVO result = new StockDecisionVO();
        result.setSecurityId(security.getSecurityId());
        result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName());
        result.setSecurityType(security.getSecurityType());
        result.setAnalyzedTime(LocalDateTime.now());
        return result;
    }

    private Map<Long, RealtimeQuoteVO> loadRealtimeQuoteMap(List<QuantSecurityEntity> securities, boolean forceRefresh) {
        try {
            return marketService.getRealtimeQuotes(securities, forceRefresh).stream()
                    .collect(Collectors.toMap(RealtimeQuoteVO::getSecurityId, Function.identity(), (a, b) -> a));
        } catch (Exception ignored) {
            return new HashMap<>();
        }
    }

    private BigDecimal resolveCurrentPrice(QuantSecurityEntity security, List<QuantDailyQuoteEntity> quotes, boolean forceRefresh) {
        Map<Long, RealtimeQuoteVO> quoteMap = loadRealtimeQuoteMap(Collections.singletonList(security), forceRefresh);
        RealtimeQuoteVO realtime = quoteMap.get(security.getSecurityId());
        return realtime == null || realtime.getLastPrice() == null ? validClose(quotes.get(quotes.size() - 1)) : realtime.getLastPrice();
    }

    private List<QuantDailyQuoteEntity> loadDailyQuotes(Long securityId) {
        return dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, securityId)
                .eq(QuantDailyQuoteEntity::getAdjustType, ADJUST_FORWARD)
                .orderByAsc(QuantDailyQuoteEntity::getTradeDate));
    }

    private BigDecimal latestClose(Long securityId) {
        List<QuantDailyQuoteEntity> list = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, securityId)
                .eq(QuantDailyQuoteEntity::getAdjustType, ADJUST_FORWARD)
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0).getClosePrice();
    }

    private List<QuantPositionEntity> listOwnedPositions(Long employeeId) {
        return quantPositionDao.selectList(new LambdaQueryWrapper<QuantPositionEntity>()
                .eq(QuantPositionEntity::getEmployeeId, employeeId)
                .eq(QuantPositionEntity::getDeletedFlag, false)
                .orderByDesc(QuantPositionEntity::getPositionAmount)
                .orderByDesc(QuantPositionEntity::getPositionId));
    }

    private QuantPositionEntity findPosition(Long employeeId, Long securityId) {
        return quantPositionDao.selectOne(new LambdaQueryWrapper<QuantPositionEntity>()
                .eq(QuantPositionEntity::getEmployeeId, employeeId)
                .eq(QuantPositionEntity::getSecurityId, securityId)
                .eq(QuantPositionEntity::getDeletedFlag, false)
                .last("LIMIT 1"));
    }

    private QuantPositionEntity getOwnedPosition(Long positionId, Long employeeId) {
        QuantPositionEntity entity = quantPositionDao.selectOne(new LambdaQueryWrapper<QuantPositionEntity>()
                .eq(QuantPositionEntity::getPositionId, positionId)
                .eq(QuantPositionEntity::getEmployeeId, employeeId)
                .eq(QuantPositionEntity::getDeletedFlag, false));
        if (entity == null) throw new BusinessException("持仓不存在或无权访问");
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public QuantPortfolioSettingEntity getOrCreateSetting(Long employeeId) {
        QuantPortfolioSettingEntity setting = quantPortfolioSettingDao.selectOne(new LambdaQueryWrapper<QuantPortfolioSettingEntity>()
                .eq(QuantPortfolioSettingEntity::getEmployeeId, employeeId)
                .last("LIMIT 1"));
        if (setting != null) return setting;
        setting = new QuantPortfolioSettingEntity();
        setting.setEmployeeId(employeeId);
        setting.setTotalCapital(DEFAULT_CAPITAL);
        setting.setMaxTotalPositionPct(DEFAULT_TOTAL_POSITION_PCT);
        setting.setMaxSinglePositionPct(DEFAULT_SINGLE_POSITION_PCT);
        setting.setRiskProfile("BALANCED");
        quantPortfolioSettingDao.insert(setting);
        return setting;
    }

    private void fillOverviewTotals(PortfolioOverviewVO overview, BigDecimal totalCost, BigDecimal totalMarketValue) {
        overview.setTotalPositionAmount(money(totalCost));
        overview.setTotalMarketValue(money(totalMarketValue));
        overview.setTotalProfitAmount(money(totalMarketValue.subtract(totalCost)));
        overview.setTotalProfitPct(percentRatio(totalMarketValue.subtract(totalCost), totalCost));
        overview.setTotalPositionPct(percentRatio(totalMarketValue, overview.getSetting().getTotalCapital()));
    }

    private BigDecimal resolvePositionAmount(QuantPositionEntity position) {
        if (position.getPositionAmount() != null && position.getPositionAmount().signum() > 0) return position.getPositionAmount();
        return position.getQuantity().multiply(position.getCostPrice());
    }

    private int findStartIndex(List<QuantDailyQuoteEntity> quotes, LocalDate startDate) {
        if (startDate == null) return 0;
        for (int i = 0; i < quotes.size(); i++) {
            if (!quotes.get(i).getTradeDate().isBefore(startDate)) return i;
        }
        return quotes.size();
    }

    private int findEndIndex(List<QuantDailyQuoteEntity> quotes, LocalDate endDate) {
        if (endDate == null) return quotes.size() - 1;
        for (int i = quotes.size() - 1; i >= 0; i--) {
            if (!quotes.get(i).getTradeDate().isAfter(endDate)) return i;
        }
        return -1;
    }

    private BigDecimal lotQuantity(BigDecimal cash, BigDecimal unitCost, String securityType) {
        BigDecimal raw = cash.divide(unitCost, 0, RoundingMode.DOWN);
        if ("STOCK".equalsIgnoreCase(securityType) || "ETF".equalsIgnoreCase(securityType)) {
            return raw.divide(new BigDecimal("100"), 0, RoundingMode.DOWN).multiply(new BigDecimal("100"));
        }
        return raw;
    }

    private BigDecimal sellFeeRate(BacktestForm form, String securityType) {
        BigDecimal result = form.getCommissionRate();
        if ("STOCK".equalsIgnoreCase(securityType)) {
            result = result.add(form.getStampDutyRate());
        }
        return result;
    }

    private BigDecimal validClose(QuantDailyQuoteEntity quote) {
        return quote.getClosePrice() == null ? BigDecimal.ZERO : quote.getClosePrice();
    }

    private BigDecimal percentRatio(BigDecimal value, BigDecimal base) {
        if (value == null || base == null || base.signum() == 0) return BigDecimal.ZERO;
        return value.multiply(ONE_HUNDRED).divide(base, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal money(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal price(BigDecimal value) {
        return value == null ? null : value.max(BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP);
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
