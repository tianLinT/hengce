package net.lab1024.sa.admin.module.business.quant.intraday.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPositionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPositionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioSettingEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.DecisionAnalyzeForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantDecisionService;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayDecisionDao;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayFeatureSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantAdjustFactorSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayDecisionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayFeatureSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayDecisionVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayFeatureVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantRealtimeMarketService;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** 盘中行情、PIT价格口径、分钟特征、持仓和可交易性的统一编排服务。 */
@Service
public class QuantIntradayDecisionService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal LOT = new BigDecimal("100");

    @Resource private QuantRealtimeMarketService quantRealtimeMarketService;
    @Resource private QuantMarketService quantMarketService;
    @Resource private QuantDecisionService quantDecisionService;
    @Resource private QuantPositionDao quantPositionDao;
    @Resource private QuantIntradayStrategyConfigService quantIntradayStrategyConfigService;
    @Resource private QuantMinuteBarService quantMinuteBarService;
    @Resource private QuantIntradayFeatureEngine quantIntradayFeatureEngine;
    @Resource private QuantIntradayDecisionEngine quantIntradayDecisionEngine;
    @Resource private QuantPriceBasisService quantPriceBasisService;
    @Resource private QuantTradabilityEvaluator quantTradabilityEvaluator;
    @Resource private QuantIntradayFeatureSnapshotDao quantIntradayFeatureSnapshotDao;
    @Resource private QuantIntradayDecisionDao quantIntradayDecisionDao;
    @Resource private QuantDailyQuoteDao quantDailyQuoteDao;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantRiskGateService riskGateService;

    public ResponseDTO<QuantIntradayDecisionVO> analyze(Long securityId, boolean forceRefresh) {
        return analyzeForEmployee(currentEmployeeId(), securityId, forceRefresh);
    }

    /** 为后台任务生成指定用户的盘中决策，避免依赖HTTP登录上下文。 */
    public ResponseDTO<QuantIntradayDecisionVO> analyzeForEmployee(Long employeeId, Long securityId, boolean forceRefresh) {
        if (employeeId == null) throw new BusinessException("用户ID不能为空");
        QuantSecurityEntity security = quantMarketService.getSecurity(securityId);
        QuantIntradayStrategyConfigEntity config = quantIntradayStrategyConfigService.active();

        DecisionAnalyzeForm dailyForm = new DecisionAnalyzeForm();
        dailyForm.setSecurityId(securityId);
        dailyForm.setForceRefresh(false);
        StockDecisionVO daily = quantDecisionService.analyzeForEmployee(employeeId, dailyForm).getData();
        if (daily == null) throw new BusinessException("无法生成日线方向，请先检查历史日K和因子配置");

        RealtimeMarketSnapshotVO snapshot = quantRealtimeMarketService
                .getSnapshot(securityId, config.getMainPeriod(), forceRefresh).getData();
        quantMinuteBarService.persistSnapshot(snapshot);
        List<MinuteKlineVO> completedBars = quantMinuteBarService.completedBars(snapshot);
        RealtimeMarketSnapshotVO benchmarkSnapshot = benchmarkSnapshot(security, config.getMainPeriod());
        List<MinuteKlineVO> benchmarkBars = quantMinuteBarService.completedBars(benchmarkSnapshot);
        QuantIntradayFeatureVO feature = quantIntradayFeatureEngine.evaluate(completedBars, benchmarkBars,
                benchmarkSnapshot == null ? null : benchmarkSnapshot.getSymbol(),
                benchmarkSnapshot == null ? null : benchmarkSnapshot.getSecurityName(), config);
        QuantPositionEntity position = quantPositionDao.selectOne(new LambdaQueryWrapper<QuantPositionEntity>()
                .eq(QuantPositionEntity::getEmployeeId, employeeId)
                .eq(QuantPositionEntity::getSecurityId, securityId)
                .eq(QuantPositionEntity::getDeletedFlag, false).last("LIMIT 1"));

        boolean dataValid = dataValid(snapshot, config);
        QuantAdjustFactorSnapshotEntity basis = capturePriceBasis(securityId, daily, snapshot);
        boolean priceBasisValid = basis != null;
        BigDecimal rawStopLoss = quantPriceBasisService.toRaw(daily.getStopLoss(), basis);

        QuantIntradayDecisionEngine.Input input = new QuantIntradayDecisionEngine.Input();
        input.setConfig(config); input.setFeature(feature); input.setDataValid(dataValid);
        input.setMarketStatus(snapshot == null ? "NO_DATA" : snapshot.getMarketStatus());
        input.setDailyAction(daily.getAction()); input.setHeld(position != null);
        input.setBuyAllowed("BUY".equals(daily.getAction()) || "ADD".equals(daily.getAction()));
        input.setCurrentPrice(currentPrice(snapshot, feature)); input.setStopLoss(rawStopLoss);
        QuantIntradayDecisionEngine.Evaluation evaluation = quantIntradayDecisionEngine.evaluate(input);
        QuantIntradaySecondaryConfirmationEngine.Result secondaryConfirmation = secondaryConfirmation(
                securityId, forceRefresh, completedBars, evaluation.getAction(), config);
        QuantTradabilityEvaluator.Result tradability = quantTradabilityEvaluator.evaluate(
                security, snapshot, completedBars, config, evaluation.getAction(), priceBasisValid, dataValid);
        QuantIntradayDecisionEntity previous = latestDecision(employeeId, securityId);

        QuantIntradayDecisionVO result = buildResult(employeeId, security, config, daily, snapshot,
                feature, completedBars, position, evaluation, secondaryConfirmation,
                tradability, basis, previous, dataValid);
        persist(employeeId, result, config);
        return ResponseDTO.ok(result);
    }

    public List<QuantIntradayDecisionEntity> history(Long securityId, int limit) {
        return quantIntradayDecisionDao.selectList(new LambdaQueryWrapper<QuantIntradayDecisionEntity>()
                .eq(QuantIntradayDecisionEntity::getEmployeeId, currentEmployeeId())
                .eq(QuantIntradayDecisionEntity::getSecurityId, securityId)
                .orderByDesc(QuantIntradayDecisionEntity::getDecisionId)
                .last("LIMIT " + Math.max(1, Math.min(200, limit))));
    }

    private QuantIntradayDecisionVO buildResult(Long employeeId, QuantSecurityEntity security,
            QuantIntradayStrategyConfigEntity config, StockDecisionVO daily, RealtimeMarketSnapshotVO snapshot,
            QuantIntradayFeatureVO feature, List<MinuteKlineVO> completedBars, QuantPositionEntity position,
            QuantIntradayDecisionEngine.Evaluation evaluation,
            QuantIntradaySecondaryConfirmationEngine.Result secondaryConfirmation,
            QuantTradabilityEvaluator.Result tradability,
            QuantAdjustFactorSnapshotEntity basis, QuantIntradayDecisionEntity previous, boolean dataValid) {
        QuantIntradayDecisionVO result = new QuantIntradayDecisionVO();
        LocalDateTime now = LocalDateTime.now();
        BigDecimal currentPrice = currentPrice(snapshot, feature);
        BigDecimal held = position == null || position.getQuantity() == null ? ZERO : position.getQuantity();
        BigDecimal available = position == null || position.getAvailableQuantity() == null
                ? held : position.getAvailableQuantity().min(held).max(ZERO);
        result.setTraceId(UUID.randomUUID().toString().replace("-", ""));
        result.setSecurityId(security.getSecurityId()); result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName()); result.setSecurityType(security.getSecurityType());
        result.setConfigId(config.getConfigId()); result.setConfigVersion(config.getVersionNo()); result.setConfigName(config.getVersionName());
        result.setShadowMode(Boolean.TRUE.equals(config.getShadowModeFlag())); result.setDecisionTime(now);
        result.setQuoteTime(snapshot == null || snapshot.getQuote() == null ? null : snapshot.getQuote().getQuoteTime());
        result.setValidUntil(now.plusMinutes(Math.max(1, value(config.getCooldownMinutes(), 15))));
        result.setMarketStatus(snapshot == null ? "NO_DATA" : snapshot.getMarketStatus());
        result.setStale(!dataValid); result.setRawAction(evaluation.getAction()); result.setAction(evaluation.getAction());
        result.setActionLabel(evaluation.getActionLabel()); result.setTradability(tradability.getTradability());
        result.setExecutable(tradability.isExecutable()); result.setBlockReason(tradability.getBlockReason()); result.setLimitOrderRatio(tradability.getLimitOrderRatio());
        result.setTriggerSource(triggerSource(evaluation.getAction()));
        result.setPreviousAction(previous == null ? null : previous.getAction());
        result.setTransitionReason(transitionReason(result.getPreviousAction(), result.getAction()));
        result.setPriceBasis("RAW"); result.setAdjustFactorSnapshotId(basis == null ? null : basis.getSnapshotId());
        result.setDailyAction(daily.getAction()); result.setDailyActionLabel(daily.getActionLabel()); result.setDailyScore(daily.getTotalScore());
        result.setIntradayScore(feature.getScore()); result.setCurrentPrice(price(currentPrice));
        result.setHeldQuantity(held.stripTrailingZeros()); result.setAvailableQuantity(available.stripTrailingZeros());
        BigDecimal rawDailyEntryLow = quantPriceBasisService.toRaw(daily.getEntryLow(), basis);
        BigDecimal rawDailyEntryHigh = quantPriceBasisService.toRaw(daily.getEntryHigh(), basis);
        result.setStopLoss(price(quantPriceBasisService.toRaw(daily.getStopLoss(), basis)));
        result.setTargetPrice(price(quantPriceBasisService.toRaw(daily.getTargetPrice1(), basis)));
        result.setTargetPositionPct(daily.getTargetPositionPct()); result.setFeatures(feature);
        result.setEntryLow(price(resolveEntryLow(feature, rawDailyEntryLow, currentPrice)));
        result.setEntryHigh(price(resolveEntryHigh(feature, rawDailyEntryHigh, currentPrice)));
        result.getReasons().add("日线结论“" + daily.getActionLabel() + "”，综合评分" + (daily.getTotalScore() == null ? "--" : daily.getTotalScore()) + "分");
        result.getReasons().addAll(evaluation.getReasons());
        result.getRisks().addAll(daily.getRisks() == null ? Collections.emptyList() : daily.getRisks());
        result.getRisks().addAll(evaluation.getRisks());
        if (snapshot != null && snapshot.getWarnings() != null) result.getWarnings().addAll(snapshot.getWarnings());
        result.getWarnings().addAll(feature.getWarnings());
        if (tradability.getBlockReason() != null) result.getWarnings().add(0, tradability.getBlockReason());

        BigDecimal quantity = recommendedQuantity(result.getAction(), daily, held, available, security.getSecurityType());
        quantity = capByLiquidity(quantity, currentPrice, security.getSecurityType(), tradability, config, result.getAction());
        result.setRecommendedTradeQuantity(quantity.stripTrailingZeros());
        result.setRecommendedTradeAmount(money(currentPrice == null ? ZERO : currentPrice.multiply(quantity)));
        applyIntradayBuyGate(employeeId, result, currentPrice, held, config);
        applySecondaryConfirmation(result, config, evaluation.getAction(), secondaryConfirmation);
        boolean duplicateSignal = recentDuplicate(employeeId, security.getSecurityId(), result.getAction(), config);
        if (duplicateSignal) result.getWarnings().add(0, "相同盘中交易信号仍在冷却期内，本次只刷新观察，不重复形成操作参考");
        boolean referenceAllowed = quantIntradayDecisionEngine.isTradeReference(result.getAction()) && dataValid
                && QuantMarketSession.isContinuousTrading(result.getMarketStatus()) && tradability.isExecutable() && quantity.signum() > 0;
        referenceAllowed = referenceAllowed && QuantIntradaySecondaryConfirmationEngine.allowsReference(
                Boolean.TRUE.equals(config.getShadowModeFlag()), evaluation.getAction(), secondaryConfirmation);
        if (Boolean.TRUE.equals(config.getShadowModeFlag())) referenceAllowed = false;
        if (duplicateSignal) referenceAllowed = false;
        result.setTradeReferenceAllowed(referenceAllowed);
        result.setExecutionNote(executionNote(result, config, quantity));
        if (position != null && quantity.signum() == 0 && available.signum() == 0 && isSellAction(result.getAction())) {
            result.getRisks().add(0, "已触发退出条件，但当前可卖数量为0，可能受A股T+1限制");
        }
        return result;
    }

    private QuantIntradaySecondaryConfirmationEngine.Result secondaryConfirmation(
            Long securityId, boolean forceRefresh, List<MinuteKlineVO> mainBars,
            String action, QuantIntradayStrategyConfigEntity config) {
        if (!quantIntradayDecisionEngine.isTradeReference(action)) {
            return QuantIntradaySecondaryConfirmationEngine.Result.notApplicable();
        }
        if (mainBars == null || mainBars.isEmpty()) {
            return QuantIntradaySecondaryConfirmationEngine.Result.unavailable();
        }
        MinuteKlineVO signalBar = mainBars.get(mainBars.size() - 1);
        LocalDateTime signalTime = signalBar.getBarEnd() == null ? signalBar.getTime() : signalBar.getBarEnd();
        if (signalTime == null) return QuantIntradaySecondaryConfirmationEngine.Result.unavailable();
        try {
            RealtimeMarketSnapshotVO oneMinuteSnapshot = quantRealtimeMarketService
                    .getSnapshot(securityId, "1", forceRefresh).getData();
            if (oneMinuteSnapshot == null) return QuantIntradaySecondaryConfirmationEngine.Result.unavailable();
            quantMinuteBarService.persistSnapshot(oneMinuteSnapshot);
            List<MinuteKlineVO> oneMinuteBars = quantMinuteBarService.completedBars(oneMinuteSnapshot);
            LocalDateTime asOfTime = oneMinuteBars == null || oneMinuteBars.isEmpty() ? null
                    : barEnd(oneMinuteBars.get(oneMinuteBars.size() - 1));
            return QuantIntradaySecondaryConfirmationEngine.evaluate(oneMinuteBars, signalTime, asOfTime,
                    action, value(config.getConfirmBars(), 2));
        } catch (RuntimeException ignored) {
            return QuantIntradaySecondaryConfirmationEngine.Result.unavailable();
        }
    }

    private void applySecondaryConfirmation(QuantIntradayDecisionVO result,
            QuantIntradayStrategyConfigEntity config, String rawAction,
            QuantIntradaySecondaryConfirmationEngine.Result confirmation) {
        boolean shadowMode = Boolean.TRUE.equals(config.getShadowModeFlag());
        boolean required = QuantIntradaySecondaryConfirmationEngine.requiresBuyGate(shadowMode, rawAction);
        boolean riskExit = isSellAction(rawAction);
        result.setSecondaryConfirmationMode(required ? "BUY_GATE" : riskExit ? "RISK_EXIT_OBSERVE" : "SHADOW");
        result.setSecondaryConfirmationStatus(confirmation == null ? "UNAVAILABLE" : confirmation.getStatus());
        result.setSecondaryConfirmationBars(confirmation == null ? 0 : confirmation.getBarCount());
        result.setSecondaryConfirmationTime(confirmation == null ? null : confirmation.getEvaluatedAt());
        result.setSecondaryConfirmationNote(confirmation == null ? "1分钟确认不可用" : confirmation.getNote());
        boolean passed = QuantIntradaySecondaryConfirmationEngine.allowsReference(shadowMode, rawAction, confirmation);
        result.setSecondaryConfirmationPassed(passed);
        if (required && !passed) {
            String reason = "新增买入等待信号后的1分钟连续确认：" + result.getSecondaryConfirmationNote();
            result.setTradability("SECONDARY_CONFIRMATION_BLOCKED");
            result.setExecutable(false);
            result.setBlockReason(appendBlockReason(result.getBlockReason(), reason));
            result.getWarnings().add(0, reason);
            result.getReasons().add(reason);
        } else if (required) {
            result.getReasons().add("新增买入1分钟二次确认通过：" + result.getSecondaryConfirmationNote());
        } else if (riskExit && confirmation != null) {
            result.getReasons().add("1分钟确认仅作退出证据，不阻断减仓、止损或退出：" + confirmation.getNote());
        }
    }

    private LocalDateTime barEnd(MinuteKlineVO bar) {
        return bar == null ? null : bar.getBarEnd() == null ? bar.getTime() : bar.getBarEnd();
    }

    private QuantAdjustFactorSnapshotEntity capturePriceBasis(Long securityId, StockDecisionVO daily,
            RealtimeMarketSnapshotVO snapshot) {
        if (snapshot == null || snapshot.getQuote() == null) return null;
        LocalDate tradeDate = snapshot.getDataDate() == null ? LocalDate.now() : snapshot.getDataDate();
        LocalDateTime available = snapshot.getQuote().getQuoteTime() == null ? snapshot.getFetchedAt() : snapshot.getQuote().getQuoteTime();
        if (available == null) available = LocalDateTime.now();
        return quantPriceBasisService.capture(securityId, tradeDate, snapshot.getQuote().getPrevClose(),
                daily.getCurrentPrice(), available, snapshot.getSource());
    }

    private BigDecimal currentPrice(RealtimeMarketSnapshotVO snapshot, QuantIntradayFeatureVO feature) {
        if (snapshot != null && snapshot.getQuote() != null && positive(snapshot.getQuote().getLastPrice())) {
            return snapshot.getQuote().getLastPrice();
        }
        return feature == null ? null : feature.getCurrentPrice();
    }

    private boolean dataValid(RealtimeMarketSnapshotVO snapshot, QuantIntradayStrategyConfigEntity config) {
        return dataValid(snapshot, config, LocalDateTime.now());
    }

    boolean dataValid(RealtimeMarketSnapshotVO snapshot, QuantIntradayStrategyConfigEntity config, LocalDateTime now) {
        if (snapshot == null || snapshot.isStale() || snapshot.getQuote() == null || snapshot.getDataDate() == null) return false;
        if (!snapshot.getDataDate().equals(now.toLocalDate()) || !positive(snapshot.getQuote().getLastPrice())) return false;
        if (!QuantMarketSession.isContinuousTrading(snapshot.getMarketStatus())) return true;
        if (Boolean.TRUE.equals(snapshot.getQuote().getDelayedFlag()) || snapshot.getQuote().getQuoteTime() == null) return false;
        long age = Duration.between(snapshot.getQuote().getQuoteTime(), now).getSeconds();
        long periodSeconds = periodMinutes(snapshot.getPeriod()) * 60L;
        long maximumAge = periodSeconds + Math.max(30, value(config.getFreshnessSeconds(), 120));
        long maximumFuture = periodSeconds + 30L;
        return age >= -maximumFuture && age <= maximumAge;
    }

    private int periodMinutes(String period) {
        try { return Math.max(1, Integer.parseInt(period)); } catch (Exception ignored) { return 1; }
    }

    private BigDecimal capByLiquidity(BigDecimal quantity, BigDecimal currentPrice, String securityType,
            QuantTradabilityEvaluator.Result tradability, QuantIntradayStrategyConfigEntity config, String action) {
        if (!positive(quantity) || !positive(currentPrice)) return ZERO;
        BigDecimal maxAmount = quantTradabilityEvaluator.maxReferenceAmount(tradability, config);
        if (!positive(maxAmount) || currentPrice.multiply(quantity).compareTo(maxAmount) <= 0) return quantity;
        BigDecimal capped = maxAmount.divide(currentPrice, 0, RoundingMode.DOWN);
        if ("STOCK".equalsIgnoreCase(securityType) || "ETF".equalsIgnoreCase(securityType)) {
            BigDecimal lotQuantity = capped.divide(LOT, 0, RoundingMode.DOWN).multiply(LOT);
            if (lotQuantity.signum() > 0) return lotQuantity.min(quantity);
            return isSellAction(action) ? capped.min(quantity) : ZERO;
        }
        return capped.min(quantity);
    }

    private BigDecimal recommendedQuantity(String action, StockDecisionVO daily, BigDecimal held,
            BigDecimal available, String securityType) {
        BigDecimal quantity;
        if ("BUY_PROBE".equals(action)) quantity = value(daily.getRecommendedTradeQuantity()).divide(new BigDecimal("2"), 0, RoundingMode.DOWN);
        else if ("ADD_POSITION".equals(action)) quantity = value(daily.getRecommendedTradeQuantity());
        else if ("REDUCE_POSITION".equals(action)) quantity = "SELL".equals(daily.getTradeSide())
                ? value(daily.getRecommendedTradeQuantity()).min(available) : available.multiply(new BigDecimal("0.25"));
        else if ("SELL_EXIT".equals(action) || "STOP_LOSS".equals(action)) quantity = available;
        else quantity = ZERO;
        if (("STOCK".equalsIgnoreCase(securityType) || "ETF".equalsIgnoreCase(securityType)) && quantity.signum() > 0) {
            BigDecimal lot = quantity.divide(LOT, 0, RoundingMode.DOWN).multiply(LOT);
            if (lot.signum() > 0) return lot;
            return isSellAction(action) ? quantity.setScale(0, RoundingMode.DOWN) : ZERO;
        }
        return quantity.max(ZERO);
    }

    private BigDecimal resolveEntryLow(QuantIntradayFeatureVO feature, BigDecimal dailyEntryLow, BigDecimal current) {
        BigDecimal vwap = feature.getVwap() == null ? current : feature.getVwap();
        BigDecimal low = vwap == null ? dailyEntryLow : vwap.multiply(new BigDecimal("0.997"));
        return dailyEntryLow == null ? low : low == null ? dailyEntryLow : low.max(dailyEntryLow);
    }

    private BigDecimal resolveEntryHigh(QuantIntradayFeatureVO feature, BigDecimal dailyEntryHigh, BigDecimal current) {
        BigDecimal vwap = feature.getVwap() == null ? current : feature.getVwap();
        BigDecimal high = vwap == null ? dailyEntryHigh : vwap.multiply(new BigDecimal("1.003"));
        return dailyEntryHigh == null ? high : high == null ? dailyEntryHigh : high.min(dailyEntryHigh);
    }

    private QuantIntradayDecisionEntity latestDecision(Long employeeId, Long securityId) {
        List<QuantIntradayDecisionEntity> list = quantIntradayDecisionDao.selectList(new LambdaQueryWrapper<QuantIntradayDecisionEntity>()
                .eq(QuantIntradayDecisionEntity::getEmployeeId, employeeId)
                .eq(QuantIntradayDecisionEntity::getSecurityId, securityId)
                .orderByDesc(QuantIntradayDecisionEntity::getDecisionId).last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    private boolean recentDuplicate(Long employeeId, Long securityId, String action, QuantIntradayStrategyConfigEntity config) {
        if (!quantIntradayDecisionEngine.isTradeReference(action)) return false;
        QuantIntradayDecisionEntity latest = latestDecision(employeeId, securityId);
        return latest != null && action.equals(latest.getAction()) && latest.getDecisionTime() != null
                && latest.getDecisionTime().plusMinutes(Math.max(0, value(config.getCooldownMinutes(), 15))).isAfter(LocalDateTime.now());
    }

    private String executionNote(QuantIntradayDecisionVO result, QuantIntradayStrategyConfigEntity config, BigDecimal quantity) {
        if (!result.isExecutable() && result.getBlockReason() != null) return "当前不可形成成交参考：" + result.getBlockReason();
        if (Boolean.TRUE.equals(config.getShadowModeFlag())) return "当前为影子模式：只记录信号，不形成操作执行入口";
        if (!QuantMarketSession.isContinuousTrading(result.getMarketStatus())) return "当前不是连续交易时段，仅供预判或复盘";
        if (result.isStale()) return "行情延迟或数据质量不合格，暂不操作";
        if (quantity.signum() == 0 && isSellAction(result.getAction())) return "已出现退出信号，但当前没有可卖数量";
        if (!result.isTradeReferenceAllowed() && quantIntradayDecisionEngine.isTradeReference(result.getAction())) return "相同盘中交易信号仍在冷却期内，请勿重复操作";
        return "仅供人工参考；系统不连接券商，也不会自动下单";
    }

    private void persist(Long employeeId, QuantIntradayDecisionVO result, QuantIntradayStrategyConfigEntity config) {
        QuantIntradayFeatureSnapshotEntity feature = new QuantIntradayFeatureSnapshotEntity();
        feature.setEmployeeId(employeeId); feature.setSecurityId(result.getSecurityId()); feature.setConfigId(config.getConfigId());
        feature.setCapturedAt(result.getDecisionTime()); feature.setBarTime(result.getFeatures().getLastBarTime());
        feature.setBarCount(result.getFeatures().getBarCount()); feature.setVwap(result.getFeatures().getVwap());
        feature.setEma5(result.getFeatures().getEma5()); feature.setEma10(result.getFeatures().getEma10());
        feature.setMomentum3Pct(result.getFeatures().getMomentum3Pct()); feature.setMomentum6Pct(result.getFeatures().getMomentum6Pct());
        feature.setVolumeRatio(result.getFeatures().getVolumeRatio()); feature.setPriceToVwapPct(result.getFeatures().getPriceToVwapPct());
        feature.setIntradayScore(result.getIntradayScore()); feature.setQualityStatus(result.getFeatures().getQualityStatus());
        feature.setFeatureJson(JSON.toJSONString(result.getFeatures())); feature.setCreateTime(LocalDateTime.now());
        quantIntradayFeatureSnapshotDao.insert(feature);

        QuantIntradayDecisionEntity entity = new QuantIntradayDecisionEntity();
        entity.setEmployeeId(employeeId); entity.setSecurityId(result.getSecurityId()); entity.setConfigId(config.getConfigId());
        entity.setTraceId(result.getTraceId()); entity.setDecisionSource("LIVE"); entity.setDecisionTime(result.getDecisionTime());
        entity.setSignalTime(result.getDecisionTime()); entity.setQuoteTime(result.getQuoteTime()); entity.setMarketStatus(result.getMarketStatus());
        entity.setRawAction(result.getRawAction()); entity.setAction(result.getAction()); entity.setActionLabel(result.getActionLabel());
        entity.setIntradayScore(result.getIntradayScore()); entity.setDailyAction(result.getDailyAction()); entity.setDailyScore(result.getDailyScore());
        entity.setCurrentPrice(result.getCurrentPrice()); entity.setEntryLow(result.getEntryLow()); entity.setEntryHigh(result.getEntryHigh());
        entity.setStopLoss(result.getStopLoss()); entity.setTargetPrice(result.getTargetPrice());
        entity.setRecommendedTradeQuantity(result.getRecommendedTradeQuantity()); entity.setRecommendedTradeAmount(result.getRecommendedTradeAmount());
        entity.setAvailableQuantity(result.getAvailableQuantity()); entity.setValidUntil(result.getValidUntil());
        entity.setStaleFlag(result.isStale()); entity.setShadowModeFlag(result.getShadowMode());
        entity.setTradability(result.getTradability()); entity.setExecutableFlag(result.isExecutable()); entity.setBlockReason(result.getBlockReason());
        entity.setTriggerSource(result.getTriggerSource()); entity.setPreviousAction(result.getPreviousAction());
        entity.setTransitionReason(result.getTransitionReason()); entity.setPriceBasis(result.getPriceBasis());
        entity.setAdjustFactorSnapshotId(result.getAdjustFactorSnapshotId()); entity.setClockSkewSeconds(clockSkew(result));
        entity.setReasonJson(JSON.toJSONString(result.getReasons())); entity.setRiskJson(JSON.toJSONString(result.getRisks()));
        entity.setCreateTime(LocalDateTime.now()); quantIntradayDecisionDao.insert(entity); result.setDecisionId(entity.getDecisionId());
    }

    private void applyIntradayBuyGate(Long employeeId, QuantIntradayDecisionVO result, BigDecimal currentPrice,
                                      BigDecimal heldQuantity, QuantIntradayStrategyConfigEntity config) {
        if (riskGateService == null || result == null || !isBuyAction(result.getAction())
                || !positive(result.getRecommendedTradeAmount())) return;
        QuantPortfolioSettingEntity setting = quantDecisionService.getOrCreateSetting(employeeId);
        QuantRiskGateService.BuyRequest request = new QuantRiskGateService.BuyRequest();
        request.setEmployeeId(employeeId);
        request.setSecurityId(result.getSecurityId());
        request.setStrategyScope("INTRADAY_CONFIG");
        request.setStrategyRefId(config.getConfigId());
        request.setPlannedBuyAmount(result.getRecommendedTradeAmount());
        request.setPlannedRiskAmount(resolvePlannedRiskAmount(result, currentPrice));
        request.setCurrentSecurityPositionAmount(money(value(currentPrice).multiply(value(heldQuantity))));
        request.setCurrentTotalPositionAmount(resolveCurrentTotalPositionAmount(employeeId, result.getSecurityId(), currentPrice));
        request.setTotalEquity(setting.getTotalCapital());
        request.setAvailableCash(setting.getTotalCapital().subtract(request.getCurrentTotalPositionAmount()).max(ZERO));
        request.setMaxTotalPositionPct(setting.getMaxTotalPositionPct());
        request.setMaxSinglePositionPct(setting.getMaxSinglePositionPct());
        request.setRiskBudgetPct(setting.getRiskBudgetPct());
        request.setSyncAlerts(false);
        QuantRiskGateResult gate = riskGateService.evaluateBuyRequest(request);
        if (gate == null || gate.isBuyAllowed()) {
            result.getReasons().add("新增买入门禁通过：盘中建议金额未触发现金、仓位和单笔风险预算拦截");
            return;
        }
        String reason = "统一买入门禁已拦截：" + gate.reasonText();
        result.setAction(value(heldQuantity).signum() > 0 ? "HOLD" : "BLOCKED");
        result.setActionLabel(value(heldQuantity).signum() > 0 ? "持有观察" : "禁止新增买入");
        result.setTradability("BLOCKED");
        result.setExecutable(false);
        result.setTradeReferenceAllowed(false);
        result.setBlockReason(appendBlockReason(result.getBlockReason(), reason));
        result.setRecommendedTradeQuantity(ZERO);
        result.setRecommendedTradeAmount(ZERO);
        result.getWarnings().add(0, reason + "；减仓、止损、退出不受该新增买入门禁阻断");
        result.getReasons().add(reason);
    }

    private BigDecimal resolveCurrentTotalPositionAmount(Long employeeId, Long currentSecurityId, BigDecimal currentPrice) {
        BigDecimal total = BigDecimal.ZERO;
        List<QuantPositionEntity> positions = quantPositionDao.selectList(new LambdaQueryWrapper<QuantPositionEntity>()
                .eq(QuantPositionEntity::getEmployeeId, employeeId)
                .eq(QuantPositionEntity::getDeletedFlag, false));
        for (QuantPositionEntity position : positions) {
            BigDecimal price = currentSecurityId != null && currentSecurityId.equals(position.getSecurityId())
                    ? currentPrice : latestClose(position.getSecurityId());
            BigDecimal amount = positive(price) ? price.multiply(value(position.getQuantity())) : resolvePositionAmount(position);
            total = total.add(amount);
        }
        return money(total);
    }

    private BigDecimal resolvePlannedRiskAmount(QuantIntradayDecisionVO result, BigDecimal currentPrice) {
        if (result == null || !positive(currentPrice) || !positive(result.getStopLoss())
                || !positive(result.getRecommendedTradeQuantity())) return ZERO;
        return money(currentPrice.subtract(result.getStopLoss()).max(ZERO).multiply(result.getRecommendedTradeQuantity()));
    }

    private BigDecimal resolvePositionAmount(QuantPositionEntity position) {
        if (position == null) return ZERO;
        if (positive(position.getPositionAmount())) return position.getPositionAmount();
        return value(position.getQuantity()).multiply(value(position.getCostPrice()));
    }

    private RealtimeMarketSnapshotVO benchmarkSnapshot(QuantSecurityEntity security, String period) {
        QuantSecurityEntity benchmark = resolveIntradayBenchmark(security);
        if (benchmark == null || benchmark.getSecurityId() == null
                || benchmark.getSecurityId().equals(security.getSecurityId())) return null;
        try {
            RealtimeMarketSnapshotVO snapshot = quantRealtimeMarketService.getSnapshot(benchmark.getSecurityId(), period, false).getData();
            if (snapshot == null || snapshot.isStale()) return null;
            return snapshot;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private QuantSecurityEntity resolveIntradayBenchmark(QuantSecurityEntity security) {
        for (String symbol : intradayBenchmarkCandidates(security)) {
            QuantSecurityEntity entity = securityDao.selectOne(new LambdaQueryWrapper<QuantSecurityEntity>()
                    .eq(QuantSecurityEntity::getSymbol, symbol)
                    .eq(QuantSecurityEntity::getDeletedFlag, false)
                    .last("LIMIT 1"));
            if (entity != null && ("ETF".equalsIgnoreCase(entity.getSecurityType()) || "STOCK".equalsIgnoreCase(entity.getSecurityType()))) {
                return entity;
            }
        }
        return null;
    }

    private List<String> intradayBenchmarkCandidates(QuantSecurityEntity security) {
        return QuantBenchmarkCandidateResolver.resolve(security);
    }
    private BigDecimal latestClose(Long securityId) {
        QuantDailyQuoteEntity quote = quantDailyQuoteDao.selectOne(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, securityId)
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                .last("LIMIT 1"));
        return quote == null ? null : quote.getClosePrice();
    }

    private String appendBlockReason(String original, String reason) {
        if (original == null || original.trim().isEmpty()) return reason;
        if (original.contains(reason)) return original;
        return original + "；" + reason;
    }
    private Integer clockSkew(QuantIntradayDecisionVO result) {
        if (result.getQuoteTime() == null || result.getDecisionTime() == null) return null;
        long value = Duration.between(result.getQuoteTime(), result.getDecisionTime()).getSeconds();
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    private String triggerSource(String action) { return isSellAction(action) ? "RISK_OR_MODEL" : "MODEL"; }
    private String transitionReason(String previous, String current) {
        return previous == null ? "首次生成盘中状态" : previous.equals(current) ? "状态保持" : previous + " -> " + current;
    }
    private boolean isBuyAction(String action) { return "BUY_PROBE".equals(action) || "ADD_POSITION".equals(action); }
    private boolean isSellAction(String action) { return "REDUCE_POSITION".equals(action) || "SELL_EXIT".equals(action) || "STOP_LOSS".equals(action); }
    private boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
    private int value(Integer value, int fallback) { return value == null ? fallback : value; }
    private BigDecimal value(BigDecimal value) { return value == null ? ZERO : value.max(ZERO); }
    private BigDecimal price(BigDecimal value) { return value == null ? null : value.setScale(4, RoundingMode.HALF_UP); }
    private BigDecimal money(BigDecimal value) { return value == null ? ZERO : value.setScale(2, RoundingMode.HALF_UP); }
    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
