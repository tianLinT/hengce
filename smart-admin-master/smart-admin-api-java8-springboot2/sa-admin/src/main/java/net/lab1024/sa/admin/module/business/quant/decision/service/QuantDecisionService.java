package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioSettingDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPositionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.BacktestUniverseSelectionDTO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioSettingEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPositionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BatchBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.DecisionAnalyzeForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.SegmentedBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioSettingSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PositionSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestOrderVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestFactorAttributionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestTradeVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BatchBacktestItemVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BatchBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.OrderReasonStatVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioOverviewVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioSettingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PositionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.SegmentedBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StrategyAdjustmentSuggestionVO;
import net.lab1024.sa.admin.module.business.quant.intraday.service.QuantMarketSession;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantCorporateActionDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantCorporateActionEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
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
    private QuantSecurityDao quantSecurityDao;
    @Resource
    private QuantMarketService marketService;
    @Resource
    private QuantDecisionEngine decisionEngine;
    @Resource
    private QuantFactorConfigService factorConfigService;
    @Resource
    private QuantStrategyVersionService quantStrategyVersionService;
    @Resource
    private QuantStrategyTuningEngine strategyTuningEngine;
    @Resource
    private QuantDataQualityService quantDataQualityService;
    @Resource
    private QuantTradeExecutionEngine tradeExecutionEngine;
    @Resource
    private QuantRiskGateService riskGateService;
    @Resource
    private QuantBacktestUniverseService backtestUniverseService;
    @Resource
    private QuantCorporateActionDao corporateActionDao;
    @Resource
    private QuantCorporateActionBacktestService corporateActionBacktestService;
    @Resource
    private QuantFactorScoreSnapshotService factorScoreSnapshotService;
    @Resource
    private QuantFactorPercentileService factorPercentileService;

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
        entity.setRiskBudgetPct(form.getRiskBudgetPct());
        entity.setRiskProfile(form.getRiskProfile());
        quantPortfolioSettingDao.updateById(entity);
        return ResponseDTO.ok();
    }

    public ResponseDTO<StockDecisionVO> analyze(DecisionAnalyzeForm form) {
        return analyzeForEmployee(currentEmployeeId(), form);
    }

    /** 为后台任务生成指定用户的日线决策，避免依赖HTTP登录上下文。 */
    public ResponseDTO<StockDecisionVO> analyzeForEmployee(Long employeeId, DecisionAnalyzeForm form) {
        if (employeeId == null) throw new BusinessException("用户ID不能为空");
        QuantSecurityEntity security = marketService.getSecurity(form.getSecurityId());
        List<QuantDailyQuoteEntity> quotes = loadDailyQuotes(form.getSecurityId());
        StockDecisionVO result = baseDecision(security);
        if (quotes.size() < 60) {
            result.setDataSufficient(false);
            result.setModelAction("WAIT");
            result.setAction("WAIT");
            result.setActionLabel("数据不足，暂时观望");
            result.setDataNote("至少需要60个交易日的前复权日K数据，请先同步该标的日K");
            result.setBuyAllowed(false);
            result.setRiskGateStatus("BLOCKED");
            result.getExclusionReasons().add(result.getDataNote());
            return ResponseDTO.ok(result);
        }

        QuantFactorConfigEntity activeConfig = factorConfigService.getConfig();
        QuantDecisionEngine.Metrics metrics = decisionEngine.evaluate(quotes, quotes.size() - 1,
                activeConfig, security.getSecurityType());
        if (!metrics.isSufficient()) {
            result.setDataSufficient(false);
            result.setModelAction("WAIT");
            result.setAction("WAIT");
            result.setActionLabel("数据不足，暂时观望");
            result.setDataNote("最近日K存在空值或无效价格，请重新同步该标的前复权日K");
            result.setBuyAllowed(false);
            result.setRiskGateStatus("BLOCKED");
            result.getExclusionReasons().add(result.getDataNote());
            return ResponseDTO.ok(result);
        }
        QuantPositionEntity position = findPosition(employeeId, form.getSecurityId());
        QuantPortfolioSettingEntity setting = getOrCreateSetting(employeeId);
        PriceFreshnessResult priceResult = resolveCurrentPrice(security, quotes, Boolean.TRUE.equals(form.getForceRefresh()));
        populateDecision(result, security, quotes.get(quotes.size() - 1).getTradeDate(), metrics, position, setting, priceResult.getPrice());
        applyDataFreshnessBuyGate(result, priceResult);
        applyBuyGate(employeeId, result, setting);
        populateFactorPercentiles(security, quotes.get(quotes.size() - 1).getTradeDate(), metrics, activeConfig, result);
        persistFactorSnapshot(employeeId, security, quotes.get(quotes.size() - 1).getTradeDate(), metrics, activeConfig, result, quotes);
        return ResponseDTO.ok(result);
    }


    private void populateFactorPercentiles(QuantSecurityEntity security, LocalDate quoteDate,
                                           QuantDecisionEngine.Metrics metrics, QuantFactorConfigEntity activeConfig,
                                           StockDecisionVO result) {
        if (factorPercentileService == null) return;
        result.setFactorPercentiles(factorPercentileService.calculateMarketPercentiles(security, quoteDate, activeConfig, metrics));
    }
    private void persistFactorSnapshot(Long employeeId, QuantSecurityEntity security, LocalDate quoteDate,
                                       QuantDecisionEngine.Metrics metrics, QuantFactorConfigEntity activeConfig,
                                       StockDecisionVO result, List<QuantDailyQuoteEntity> quotes) {
        if (factorScoreSnapshotService == null) return;
        QuantFactorScoreSnapshotService.SnapshotSaveResult snapshot = factorScoreSnapshotService
                .saveStockDecisionSnapshot(employeeId, security, quoteDate, metrics, activeConfig, result, quotes);
        result.setScoreSnapshotId(snapshot.getSnapshotId());
        result.setFactorSnapshotNote(snapshot.getNote());
        result.setFactorDataCutoffDate(snapshot.getDataCutoffDate() == null ? quoteDate : snapshot.getDataCutoffDate());
        result.setFinancialDisclosureDate(snapshot.getFinancialDisclosureDate());
        result.setStrategyVersionName(snapshot.getStrategyVersionName());
    }

    private void applyBuyGate(Long employeeId, StockDecisionVO result, QuantPortfolioSettingEntity setting) {
        if (riskGateService == null) return;
        if (Boolean.FALSE.equals(result.getBuyAllowed()) || "BLOCKED".equals(result.getRiskGateStatus())) {
            result.getRiskGateReasons().add("前置数据门禁已阻断新增买入，不再覆盖原阻断结论");
            return;
        }
        if (!("BUY".equals(result.getAction()) || "ADD".equals(result.getAction()))) {
            result.setBuyAllowed(true);
            result.setRiskGateStatus("OPEN");
            result.getRiskGateReasons().add("当前不是新增买入动作，减仓/止损/退出不受新增买入门禁阻断");
            return;
        }
        Long activeVersionId = quantStrategyVersionService.list().stream()
                .filter(item -> Boolean.TRUE.equals(item.getActiveFlag())).map(item -> item.getVersionId()).findFirst().orElse(null);
        QuantRiskGateService.BuyRequest request = new QuantRiskGateService.BuyRequest();
        request.setEmployeeId(employeeId);
        request.setSecurityId(result.getSecurityId());
        request.setStrategyScope("FACTOR_VERSION");
        request.setStrategyRefId(activeVersionId);
        request.setPlannedBuyAmount(result.getRecommendedTradeAmount());
        request.setPlannedRiskAmount(resolvePlannedRiskAmount(result));
        request.setCurrentSecurityPositionAmount(resolveSecurityPositionAmount(result));
        request.setCurrentTotalPositionAmount(resolveCurrentTotalPositionAmount(employeeId, result.getSecurityId(), result.getCurrentPrice()));
        request.setTotalEquity(setting.getTotalCapital());
        request.setAvailableCash(setting.getTotalCapital().subtract(request.getCurrentTotalPositionAmount()).max(BigDecimal.ZERO));
        request.setMaxTotalPositionPct(setting.getMaxTotalPositionPct());
        request.setMaxSinglePositionPct(setting.getMaxSinglePositionPct());
        request.setRiskBudgetPct(setting.getRiskBudgetPct());
        QuantRiskGateResult gateResult = riskGateService.evaluateBuyRequest(request);
        result.setBuyAllowed(gateResult.isBuyAllowed());
        result.setRiskGateStatus(gateResult.getGateStatus());
        result.getRiskGateReasons().addAll(gateResult.getReasons().stream()
                .map(QuantRiskGateResult.Reason::getMessage).collect(Collectors.toList()));
        if (gateResult.isBuyAllowed()) {
            result.getRiskGateReasons().add("新增买入门禁通过：现金、总仓位、单只仓位和单笔风险预算未触发拦截");
            return;
        }
        String reason = "统一买入门禁已拦截：" + gateResult.reasonText();
        result.setBuyBlockReason(reason);
        result.setAction(Boolean.TRUE.equals(result.getHeldFlag()) ? "HOLD" : "WAIT");
        result.setActionLabel(Boolean.TRUE.equals(result.getHeldFlag()) ? "持有观察" : "暂时观望");
        result.setTradeSide("NONE");
        result.setRecommendedTradeQuantity(BigDecimal.ZERO);
        result.setRecommendedTradeAmount(BigDecimal.ZERO);
        result.setOperationRatioPct(BigDecimal.ZERO);
        result.setTargetPositionPct(result.getPositionPct() == null ? BigDecimal.ZERO : result.getPositionPct());
        result.setEstimatedRemainingQuantity(result.getQuantity() == null ? BigDecimal.ZERO : result.getQuantity());
        result.setEstimatedRemainingAmount(result.getCurrentPrice().multiply(result.getEstimatedRemainingQuantity()).setScale(2, RoundingMode.HALF_UP));
        result.setPositionPlanDescription(reason + "；本次不新增仓位，风险退出动作始终允许");
        result.setDataNote(appendNote(result.getDataNote(), reason));
        result.getExclusionReasons().add(reason);
        result.getDegradationReasons().add("模型动作" + result.getModelAction() + "因统一买入门禁降级为" + result.getAction());
        result.getRisks().add(0, reason);
    }

    public ResponseDTO<BacktestResultVO> backtest(BacktestForm form) {
        QuantSecurityEntity security = marketService.getSecurity(form.getSecurityId());
        quantDataQualityService.requireComplete(form.getSecurityId(), "回测");
        String adjustType = normalizeAdjustType(form.getAdjustType());
        form.setAdjustType(adjustType);
        List<QuantDailyQuoteEntity> quotes = loadDailyQuotes(form.getSecurityId(), adjustType);
        if (quotes.size() < 61) {
            return ResponseDTO.userErrorParam("回测至少需要61个交易日的" + adjustTypeName(adjustType) + "日K数据");
        }
        LocalDate requestedStart = form.getStartDate();
        LocalDate requestedEnd = normalizeCompletedDailyEndDate(form.getEndDate());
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

    public ResponseDTO<BatchBacktestResultVO> batchBacktest(BatchBacktestForm form) {
        LocalDate requestedEnd = normalizeCompletedDailyEndDate(form.getEndDate());
        if (form.getStartDate() != null && requestedEnd != null && form.getStartDate().isAfter(requestedEnd)) {
            return ResponseDTO.userErrorParam("开始日期不能晚于结束日期");
        }
        QuantFactorConfigEntity backtestConfig = quantStrategyVersionService.getConfig(form.getStrategyVersionId());
        if (backtestConfig == null) return ResponseDTO.userErrorParam("所选策略版本不存在");
        BacktestUniverseSelectionDTO universeSelection = backtestUniverseService.select(form);
        List<QuantSecurityEntity> securities = universeSelection.getSecurities();
        BatchBacktestResultVO batch = new BatchBacktestResultVO();
        int qualitySkipped = universeSelection.getDataExcludedCount();
        batch.setEligibleUniverseCount(universeSelection.getEligibleCount());
        batch.setIndustryScope(universeSelection.getIndustryScope());
        batch.setSelectionNote(universeSelection.getSelectionNote());
        batch.setDataQualitySkippedCount(qualitySkipped);
        batch.setDataQualityNote(qualitySkipped == 0 ? "本次股票池数据质量均已通过"
                : qualitySkipped + "只行业范围内标的因数据未检查、质量不完整或日K不足61天被排除，请到标的中心检查数据");
        batch.setTestedCount(securities.size());
        List<BatchBacktestSample> tuningSamples = new ArrayList<>();
        BigDecimal strategySum = BigDecimal.ZERO;
        BigDecimal benchmarkSum = BigDecimal.ZERO;
        BigDecimal drawdownSum = BigDecimal.ZERO;
        BigDecimal grossProfit = BigDecimal.ZERO;
        BigDecimal grossLoss = BigDecimal.ZERO;
        long holdingDaysSum = 0;
        int completedTrades = 0;
        int noTradeCount = 0;
        int profitableCount = 0;
        int outperformCount = 0;

        BacktestForm singleForm = new BacktestForm();
        singleForm.setStartDate(form.getStartDate());
        singleForm.setEndDate(requestedEnd);
        singleForm.setInitialCapital(form.getInitialCapital());
        singleForm.setMaxTotalPositionPct(form.getMaxTotalPositionPct());
        singleForm.setMaxSinglePositionPct(form.getMaxSinglePositionPct());
        singleForm.setRiskBudgetPct(form.getRiskBudgetPct());
        singleForm.setCommissionRate(form.getCommissionRate());
        singleForm.setMinimumCommission(form.getMinimumCommission());
        singleForm.setStampDutyRate(form.getStampDutyRate());
        singleForm.setTransferFeeRate(form.getTransferFeeRate());
        singleForm.setSlippageRate(form.getSlippageRate());
        singleForm.setMaxParticipationPct(form.getMaxParticipationPct());
        singleForm.setAdjustType(normalizeAdjustType(form.getAdjustType()));
        for (QuantSecurityEntity security : securities) {
            try {
                List<QuantDailyQuoteEntity> quotes = loadDailyQuotes(security.getSecurityId(), singleForm.getAdjustType());
                int startIndex = Math.max(60, findStartIndex(quotes, form.getStartDate()));
                if (form.getStartDate() == null) {
                    startIndex = Math.max(60, quotes.size() - 250);
                }
                int endIndex = findEndIndex(quotes, requestedEnd);
                if (quotes.size() < 61 || startIndex > endIndex) {
                    continue;
                }
                singleForm.setSecurityId(security.getSecurityId());
                BacktestResultVO result = runBacktest(security, quotes, startIndex, endIndex, singleForm, backtestConfig);
                tuningSamples.add(new BatchBacktestSample(security, quotes, startIndex, endIndex));
                BatchBacktestItemVO item = new BatchBacktestItemVO();
                item.setSecurityId(security.getSecurityId());
                item.setSymbol(security.getSymbol());
                item.setSecurityName(security.getSecurityName());
                item.setSecurityType(security.getSecurityType());
                item.setStrategyReturnPct(result.getTotalReturnPct());
                item.setBenchmarkReturnPct(result.getBenchmarkReturnPct());
                item.setExcessReturnPct(result.getTotalReturnPct().subtract(result.getBenchmarkReturnPct()));
                item.setMaxDrawdownPct(result.getMaxDrawdownPct());
                item.setWinRatePct(result.getWinRatePct());
                item.setTradeCount(result.getTradeCount());
                item.setProfitable(result.getTotalReturnPct().signum() > 0);
                item.setOutperform(item.getExcessReturnPct().signum() > 0);
                batch.getItems().add(item);
                strategySum = strategySum.add(item.getStrategyReturnPct());
                benchmarkSum = benchmarkSum.add(item.getBenchmarkReturnPct());
                drawdownSum = drawdownSum.add(item.getMaxDrawdownPct());
                if (result.getTradeCount() == 0) noTradeCount++;
                for (BacktestTradeVO trade : result.getTrades()) {
                    if (trade.getProfitAmount() != null && trade.getProfitAmount().signum() > 0) grossProfit = grossProfit.add(trade.getProfitAmount());
                    if (trade.getProfitAmount() != null && trade.getProfitAmount().signum() < 0) grossLoss = grossLoss.add(trade.getProfitAmount().abs());
                    if (trade.getBuyDate() != null && trade.getSellDate() != null) {
                        holdingDaysSum += Math.max(1, ChronoUnit.DAYS.between(trade.getBuyDate(), trade.getSellDate()));
                        completedTrades++;
                    }
                }
                if (item.getProfitable()) profitableCount++;
                if (item.getOutperform()) outperformCount++;
            } catch (RuntimeException ignored) {
                // One invalid security must not stop the rest of the batch.
            }
        }
        int successCount = batch.getItems().size();
        batch.setSuccessCount(successCount);
        batch.setSkippedCount(batch.getTestedCount() - successCount);
        batch.setProfitableCount(profitableCount);
        batch.setProfitableRatePct(average(BigDecimal.valueOf(profitableCount * 100L), successCount));
        batch.setOutperformCount(outperformCount);
        batch.setOutperformRatePct(average(BigDecimal.valueOf(outperformCount * 100L), successCount));
        batch.setAverageStrategyReturnPct(average(strategySum, successCount));
        batch.setAverageBenchmarkReturnPct(average(benchmarkSum, successCount));
        batch.setAverageExcessReturnPct(average(strategySum.subtract(benchmarkSum), successCount));
        batch.setAverageMaxDrawdownPct(average(drawdownSum, successCount));
        batch.setNoTradeCount(noTradeCount);
        batch.setProfitFactor(grossLoss.signum() == 0 ? null
                : grossProfit.divide(grossLoss, 2, RoundingMode.HALF_UP));
        batch.setAverageHoldingDays(average(BigDecimal.valueOf(holdingDaysSum), completedTrades));
        List<BigDecimal> returns = batch.getItems().stream().map(BatchBacktestItemVO::getStrategyReturnPct).sorted().collect(Collectors.toList());
        List<BigDecimal> drawdowns = batch.getItems().stream().map(BatchBacktestItemVO::getMaxDrawdownPct).sorted().collect(Collectors.toList());
        batch.setMedianStrategyReturnPct(median(returns));
        batch.setMedianMaxDrawdownPct(median(drawdowns));
        batch.setBestStrategyReturnPct(returns.isEmpty() ? BigDecimal.ZERO : returns.get(returns.size() - 1));
        batch.setWorstStrategyReturnPct(returns.isEmpty() ? BigDecimal.ZERO : returns.get(0));
        batch.setTrimmedAverageStrategyReturnPct(trimmedAverage(returns));
        evaluateBatchQualification(batch);
        if (qualitySkipped > 0) batch.getQualificationNotes().add(0, batch.getDataQualityNote());
        buildAdjustmentSuggestions(batch, backtestConfig, form, tuningSamples);
        return ResponseDTO.ok(batch);
    }

    public ResponseDTO<SegmentedBacktestResultVO> segmentedBacktest(SegmentedBacktestForm form) {
        if (form.getTuningStartDate().isAfter(form.getTuningEndDate())
                || form.getValidationStartDate().isAfter(form.getValidationEndDate())) {
            return ResponseDTO.userErrorParam("分段验证的开始日期不能晚于结束日期");
        }
        if (!form.getValidationStartDate().isAfter(form.getTuningEndDate())) {
            return ResponseDTO.userErrorParam("样本外区间必须晚于调参区间，两个区间不能重叠");
        }
        BatchBacktestForm tuning = copyBatchForm(form, form.getTuningStartDate(), form.getTuningEndDate());
        BatchBacktestForm validation = copyBatchForm(form, form.getValidationStartDate(), form.getValidationEndDate());
        ResponseDTO<BatchBacktestResultVO> tuningResponse = batchBacktest(tuning);
        if (!tuningResponse.getOk()) return ResponseDTO.userErrorParam(tuningResponse.getMsg());
        ResponseDTO<BatchBacktestResultVO> validationResponse = batchBacktest(validation);
        if (!validationResponse.getOk()) return ResponseDTO.userErrorParam(validationResponse.getMsg());
        SegmentedBacktestResultVO result = new SegmentedBacktestResultVO();
        result.setTuningResult(tuningResponse.getData());
        result.setValidationResult(validationResponse.getData());
        boolean tuningOk = Boolean.TRUE.equals(result.getTuningResult().getQualified());
        boolean validationOk = Boolean.TRUE.equals(result.getValidationResult().getQualified());
        if (tuningOk && validationOk) {
            result.setConclusion("STABLE"); result.setConclusionLabel("样本外验证通过");
            result.setDescription("两个区间均达到模拟盘参考标准，可以进入模拟盘继续验证，不代表可以直接实盘。");
        } else if (tuningOk) {
            result.setConclusion("OVERFIT"); result.setConclusionLabel("可能存在过度拟合");
            result.setDescription("调参区达标但样本外区间未达标，当前参数不建议进入模拟盘。");
        } else {
            result.setConclusion("NOT_QUALIFIED"); result.setConclusionLabel("调参区尚未达标");
            result.setDescription("先调整策略或扩大数据范围，调参区达标后再看样本外结果。");
        }
        return ResponseDTO.ok(result);
    }

    private BatchBacktestForm copyBatchForm(BatchBacktestForm source, LocalDate startDate, LocalDate endDate) {
        BatchBacktestForm target = new BatchBacktestForm();
        target.setStrategyVersionId(source.getStrategyVersionId());
        target.setSecurityType(source.getSecurityType());
        target.setIndustrySectorCodes(source.getIndustrySectorCodes() == null
                ? new ArrayList<>() : new ArrayList<>(source.getIndustrySectorCodes()));
        target.setStartDate(startDate); target.setEndDate(endDate);
        target.setInitialCapital(source.getInitialCapital());
        target.setMaxTotalPositionPct(source.getMaxTotalPositionPct());
        target.setMaxSinglePositionPct(source.getMaxSinglePositionPct());
        target.setRiskBudgetPct(source.getRiskBudgetPct());
        target.setCommissionRate(source.getCommissionRate());
        target.setMinimumCommission(source.getMinimumCommission());
        target.setStampDutyRate(source.getStampDutyRate());
        target.setTransferFeeRate(source.getTransferFeeRate());
        target.setSlippageRate(source.getSlippageRate());
        target.setMaxParticipationPct(source.getMaxParticipationPct());
        target.setLimit(source.getLimit());
        return target;
    }

    private BigDecimal average(BigDecimal total, int count) {
        return count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal median(List<BigDecimal> values) {
        if (values.isEmpty()) return BigDecimal.ZERO;
        int middle = values.size() / 2;
        return values.size() % 2 == 1 ? values.get(middle)
                : values.get(middle - 1).add(values.get(middle)).divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal trimmedAverage(List<BigDecimal> values) {
        if (values.isEmpty()) return BigDecimal.ZERO;
        int trim = values.size() >= 20 ? Math.max(1, (int) Math.floor(values.size() * 0.05)) : 0;
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = trim; i < values.size() - trim; i++) sum = sum.add(values.get(i));
        return average(sum, values.size() - trim * 2);
    }

    private void evaluateBatchQualification(BatchBacktestResultVO result) {
        boolean qualified = true;
        if (result.getSuccessCount() < 100) {
            qualified = false; result.getQualificationNotes().add("有效标的不足100只");
        }
        if (result.getProfitableRatePct().compareTo(new BigDecimal("55")) < 0) {
            qualified = false; result.getQualificationNotes().add("盈利标的比例低于55%");
        }
        if (result.getOutperformRatePct().compareTo(new BigDecimal("60")) < 0) {
            qualified = false; result.getQualificationNotes().add("跑赢基准比例低于60%");
        }
        if (result.getMedianStrategyReturnPct().signum() <= 0) {
            qualified = false; result.getQualificationNotes().add("策略收益中位数未大于0");
        }
        if (result.getAverageExcessReturnPct().signum() <= 0) {
            qualified = false; result.getQualificationNotes().add("平均超额收益未大于0");
        }
        if (result.getAverageMaxDrawdownPct().abs().compareTo(new BigDecimal("15")) > 0) {
            qualified = false; result.getQualificationNotes().add("平均最大回撤超过15%");
        }
        if (qualified) result.getQualificationNotes().add("达到进入模拟盘验证的参考标准，不代表可以直接实盘");
        result.setQualified(qualified);
    }

    private void buildAdjustmentSuggestions(BatchBacktestResultVO result, QuantFactorConfigEntity config,
                                            BatchBacktestForm form, List<BatchBacktestSample> samples) {
        if (Boolean.TRUE.equals(result.getQualified())) return;
        if (result.getSuccessCount() < 100) {
            addUnavailableSuggestion(result, "有效样本不足",
                    "当前只有" + result.getSuccessCount() + "只标的成功回测，无法可靠判断参数优劣。",
                    "先完整同步日K，并把最多标的提高到至少100只",
                    "有效样本不足100只，不执行自动参数搜索");
            return;
        }

        BatchBacktestResultVO tuningBaseline = evaluateSplitWindow(samples, form, config, false);
        BatchBacktestResultVO validationBaseline = evaluateSplitWindow(samples, form, config, true);
        if (tuningBaseline.getSuccessCount() < 30 || validationBaseline.getSuccessCount() < 30) {
            addUnavailableSuggestion(result, "分段验证样本不足",
                    "本次回测区间过短，或调参区、验证区的有效标的不足30只。",
                    "扩大回测区间，确保每只标的至少包含120个有效交易日",
                    "未执行候选参数比较，避免使用同一段短样本反复调参");
            return;
        }

        List<QuantStrategyTuningEngine.Candidate> candidates = strategyTuningEngine.generateCandidates(tuningBaseline, config);
        if (candidates.isEmpty()) {
            addUnavailableSuggestion(result, "分段表现不一致",
                    "完整区间未达标，但前70%调参区没有产生可验证的参数调整方向。",
                    "检查市场环境变化、数据质量或改用滚动验证",
                    "系统不会根据后30%验证区倒推参数，避免验证集泄漏");
            return;
        }
        Map<String, ValidatedCandidate> bestByIssue = new HashMap<>();
        List<String> issueOrder = new ArrayList<>();
        for (QuantStrategyTuningEngine.Candidate candidate : candidates) {
            BatchBacktestResultVO proposedResult = evaluateSplitWindow(samples, form, candidate.getProposedConfig(), true);
            QuantStrategyTuningEngine.Assessment assessment = strategyTuningEngine.assess(candidate, validationBaseline, proposedResult);
            ValidatedCandidate evaluated = new ValidatedCandidate(candidate, assessment);
            ValidatedCandidate current = bestByIssue.get(candidate.getIssue());
            if (current == null) {
                bestByIssue.put(candidate.getIssue(), evaluated);
                issueOrder.add(candidate.getIssue());
            } else if (isBetterCandidate(evaluated, current)) {
                bestByIssue.put(candidate.getIssue(), evaluated);
            }
        }
        for (String issue : issueOrder) {
            ValidatedCandidate evaluated = bestByIssue.get(issue);
            QuantStrategyTuningEngine.Candidate candidate = evaluated.candidate;
            QuantStrategyTuningEngine.Assessment assessment = evaluated.assessment;
            StrategyAdjustmentSuggestionVO suggestion = new StrategyAdjustmentSuggestionVO();
            suggestion.setIssue(candidate.getIssue());
            suggestion.setReason(candidate.getReason());
            suggestion.setAdjustments(candidate.getAdjustments());
            suggestion.setExpectedEffect(candidate.getExpectedEffect());
            suggestion.setValidated(assessment.isAccepted());
            suggestion.setValidationScoreImprovement(assessment.getScoreImprovement());
            suggestion.setValidationSummary(assessment.getSummary());
            suggestion.setApplicable(assessment.isAccepted());
            // 未通过候选仍保留参数供创建“观察版本”；applicable=false 明确禁止将其视为采纳建议。
            suggestion.setProposedConfig(candidate.getProposedConfig());
            result.getAdjustmentSuggestions().add(suggestion);
        }
    }

    private boolean isBetterCandidate(ValidatedCandidate candidate, ValidatedCandidate current) {
        if (candidate.assessment.isAccepted() != current.assessment.isAccepted()) {
            return candidate.assessment.isAccepted();
        }
        return candidate.assessment.getScoreImprovement().compareTo(current.assessment.getScoreImprovement()) > 0;
    }

    private void addUnavailableSuggestion(BatchBacktestResultVO result, String issue, String reason,
                                          String action, String validationSummary) {
        StrategyAdjustmentSuggestionVO suggestion = new StrategyAdjustmentSuggestionVO();
        suggestion.setIssue(issue);
        suggestion.setReason(reason);
        suggestion.setAdjustments(Collections.singletonList(action));
        suggestion.setExpectedEffect("先提高评价可信度，暂不修改策略参数");
        suggestion.setApplicable(false);
        suggestion.setValidated(false);
        suggestion.setValidationScoreImprovement(BigDecimal.ZERO);
        suggestion.setValidationSummary(validationSummary);
        result.getAdjustmentSuggestions().add(suggestion);
    }

    private BatchBacktestResultVO evaluateSplitWindow(List<BatchBacktestSample> samples, BatchBacktestForm form,
                                                       QuantFactorConfigEntity config, boolean validationWindow) {
        BatchBacktestResultVO result = new BatchBacktestResultVO();
        result.setTestedCount(samples.size());
        BigDecimal strategySum = BigDecimal.ZERO;
        BigDecimal benchmarkSum = BigDecimal.ZERO;
        BigDecimal drawdownSum = BigDecimal.ZERO;
        int profitableCount = 0;
        int outperformCount = 0;
        int noTradeCount = 0;
        List<BigDecimal> returns = new ArrayList<>();
        List<BigDecimal> drawdowns = new ArrayList<>();
        LocalDate requestedEnd = normalizeCompletedDailyEndDate(form.getEndDate());
        BacktestForm singleForm = new BacktestForm();
        singleForm.setStartDate(form.getStartDate());
        singleForm.setEndDate(requestedEnd);
        singleForm.setInitialCapital(form.getInitialCapital());
        singleForm.setMaxTotalPositionPct(form.getMaxTotalPositionPct());
        singleForm.setMaxSinglePositionPct(form.getMaxSinglePositionPct());
        singleForm.setRiskBudgetPct(form.getRiskBudgetPct());
        singleForm.setCommissionRate(form.getCommissionRate());
        singleForm.setMinimumCommission(form.getMinimumCommission());
        singleForm.setStampDutyRate(form.getStampDutyRate());
        singleForm.setTransferFeeRate(form.getTransferFeeRate());
        singleForm.setSlippageRate(form.getSlippageRate());
        singleForm.setMaxParticipationPct(form.getMaxParticipationPct());

        for (BatchBacktestSample sample : samples) {
            if (sample.validationStartIndex < 0) continue;
            int windowStartIndex = validationWindow ? sample.validationStartIndex : sample.startIndex;
            int windowEndIndex = validationWindow ? sample.endIndex : sample.validationStartIndex - 1;
            if (windowStartIndex > windowEndIndex) continue;
            try {
                singleForm.setSecurityId(sample.security.getSecurityId());
                BacktestResultVO backtest = runBacktest(sample.security, sample.quotes, windowStartIndex,
                        windowEndIndex, singleForm, config);
                BigDecimal strategyReturn = backtest.getTotalReturnPct();
                BigDecimal benchmarkReturn = backtest.getBenchmarkReturnPct();
                BigDecimal excessReturn = strategyReturn.subtract(benchmarkReturn);
                strategySum = strategySum.add(strategyReturn);
                benchmarkSum = benchmarkSum.add(benchmarkReturn);
                drawdownSum = drawdownSum.add(backtest.getMaxDrawdownPct());
                returns.add(strategyReturn);
                drawdowns.add(backtest.getMaxDrawdownPct());
                if (strategyReturn.signum() > 0) profitableCount++;
                if (excessReturn.signum() > 0) outperformCount++;
                if (backtest.getTradeCount() == 0) noTradeCount++;
            } catch (RuntimeException ignored) {
                // A candidate must be compared on the same valid subset without interrupting the batch.
            }
        }
        returns.sort(BigDecimal::compareTo);
        drawdowns.sort(BigDecimal::compareTo);
        int successCount = returns.size();
        result.setSuccessCount(successCount);
        result.setSkippedCount(result.getTestedCount() - successCount);
        result.setProfitableCount(profitableCount);
        result.setProfitableRatePct(average(BigDecimal.valueOf(profitableCount * 100L), successCount));
        result.setOutperformCount(outperformCount);
        result.setOutperformRatePct(average(BigDecimal.valueOf(outperformCount * 100L), successCount));
        result.setAverageStrategyReturnPct(average(strategySum, successCount));
        result.setAverageBenchmarkReturnPct(average(benchmarkSum, successCount));
        result.setAverageExcessReturnPct(average(strategySum.subtract(benchmarkSum), successCount));
        result.setAverageMaxDrawdownPct(average(drawdownSum, successCount));
        result.setMedianStrategyReturnPct(median(returns));
        result.setMedianMaxDrawdownPct(median(drawdowns));
        result.setTrimmedAverageStrategyReturnPct(trimmedAverage(returns));
        result.setBestStrategyReturnPct(returns.isEmpty() ? BigDecimal.ZERO : returns.get(returns.size() - 1));
        result.setWorstStrategyReturnPct(returns.isEmpty() ? BigDecimal.ZERO : returns.get(0));
        result.setNoTradeCount(noTradeCount);
        return result;
    }

    private static class BatchBacktestSample {
        private final QuantSecurityEntity security;
        private final List<QuantDailyQuoteEntity> quotes;
        private final int startIndex;
        private final int endIndex;
        private final int validationStartIndex;

        private BatchBacktestSample(QuantSecurityEntity security, List<QuantDailyQuoteEntity> quotes,
                                    int startIndex, int endIndex) {
            this.security = security;
            this.quotes = quotes;
            this.startIndex = startIndex;
            this.endIndex = endIndex;
            int totalTradingDays = endIndex - startIndex + 1;
            int validationDays = Math.max(40, totalTradingDays * 30 / 100);
            this.validationStartIndex = totalTradingDays < 120 ? -1 : Math.max(startIndex, endIndex - validationDays + 1);
        }
    }

    private static class ValidatedCandidate {
        private final QuantStrategyTuningEngine.Candidate candidate;
        private final QuantStrategyTuningEngine.Assessment assessment;

        private ValidatedCandidate(QuantStrategyTuningEngine.Candidate candidate,
                                   QuantStrategyTuningEngine.Assessment assessment) {
            this.candidate = candidate;
            this.assessment = assessment;
        }
    }
    private BacktestResultVO runBacktest(QuantSecurityEntity security, List<QuantDailyQuoteEntity> quotes,
                                         int startIndex, int endIndex, BacktestForm form) {
        return runBacktest(security, quotes, startIndex, endIndex, form, factorConfigService.getConfig());
    }

    private BacktestResultVO runBacktest(QuantSecurityEntity security, List<QuantDailyQuoteEntity> quotes,
                                         int startIndex, int endIndex, BacktestForm form,
                                         QuantFactorConfigEntity strategyConfig) {
        BacktestResultVO result = new BacktestResultVO();
        result.setSecurityId(security.getSecurityId()); result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName()); result.setStartDate(quotes.get(startIndex).getTradeDate());
        result.setEndDate(quotes.get(endIndex).getTradeDate()); result.setInitialCapital(money(form.getInitialCapital()));
        String adjustType = normalizeAdjustType(form.getAdjustType());
        result.setAdjustType(adjustType);
        result.setStrategyDescription("T日收盘评分、T+1交易日成交；按风险预算和仓位上限计算100股整数手，并执行最低佣金、税费、滑点、停牌、涨跌停、部分减仓和冷静期；复权口径：" + adjustTypeName(adjustType));

        BigDecimal cash = form.getInitialCapital();
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal positionCost = BigDecimal.ZERO;
        BigDecimal averageEntryPrice = BigDecimal.ZERO;
        BigDecimal stopLoss = null;
        BigDecimal targetPrice = null;
        LocalDate firstBuyDate = null;
        LocalDate lastBuyDate = null;
        BigDecimal benchmarkBase = validClose(quotes.get(startIndex));
        BigDecimal peakEquity = form.getInitialCapital();
        BigDecimal maxDrawdown = BigDecimal.ZERO;
        BigDecimal totalFee = BigDecimal.ZERO;
        Map<String, FactorExposure> openFactorExposureMap = new HashMap<>();
        Map<String, FactorAttributionAccumulator> factorAttributionMap = new HashMap<>();
        int buyIndex = -1;
        int lastExitIndex = Integer.MIN_VALUE / 2;
        List<QuantCorporateActionEntity> corporateActions = loadCorporateActions(security.getSecurityId(), result.getStartDate(),
                result.getEndDate(), adjustType);
        int corporateActionCount = 0;
        BigDecimal corporateActionCashAmount = BigDecimal.ZERO;
        BigDecimal corporateActionShareDelta = BigDecimal.ZERO;
        StringBuilder corporateActionNote = new StringBuilder();

        for (int i = startIndex; i <= endIndex; i++) {
            QuantDailyQuoteEntity today = quotes.get(i);
            QuantDecisionEngine.Metrics signal = decisionEngine.evaluate(quotes, i - 1, strategyConfig,
                    security.getSecurityType());
            LocalDate signalDate = quotes.get(i - 1).getTradeDate();
            BigDecimal open = today.getOpenPrice();
            boolean soldToday = false;

            if (quantity.signum() > 0) {
                QuantCorporateActionBacktestService.Adjustment adjustment = corporateActionBacktestService.apply(
                        today.getTradeDate(), quantity, positionCost, averageEntryPrice, stopLoss, targetPrice, cash, corporateActions);
                if (adjustment.isApplied()) {
                    cash = cash.add(adjustment.getCashDelta());
                    quantity = adjustment.getQuantity();
                    positionCost = adjustment.getPositionCost();
                    averageEntryPrice = adjustment.getAveragePrice();
                    stopLoss = adjustment.getStopLoss();
                    targetPrice = adjustment.getTargetPrice();
                    corporateActionCount += adjustment.getActionCount();
                    corporateActionCashAmount = corporateActionCashAmount.add(adjustment.getCashDelta());
                    corporateActionShareDelta = corporateActionShareDelta.add(adjustment.getShareDelta());
                    appendCorporateActionNote(corporateActionNote, today.getTradeDate(), adjustment.getNote());
                }
            }

            if (quantity.signum() > 0) {
                String exitReason = null;
                BigDecimal rawSellPrice = null;
                boolean stopTriggered = today.getLowPrice() != null && stopLoss != null && today.getLowPrice().compareTo(stopLoss) <= 0;
                boolean targetTriggered = today.getHighPrice() != null && targetPrice != null && today.getHighPrice().compareTo(targetPrice) >= 0;
                if (stopTriggered) {
                    rawSellPrice = open != null && open.compareTo(stopLoss) < 0 ? open : stopLoss;
                    exitReason = targetTriggered ? "同日止损止盈均触发，保守按ATR止损" : "ATR止损";
                } else if (targetTriggered) {
                    rawSellPrice = targetPrice; exitReason = "ATR止盈";
                } else if (signal.isSufficient() && signal.getScore() < strategyConfig.getSellScore()) {
                    rawSellPrice = open; exitReason = "评分转弱，清仓";
                } else if (signal.isSufficient() && signal.getScore() < strategyConfig.getHoldScore()) {
                    rawSellPrice = open; exitReason = "评分转弱，减仓" + strategyConfig.getReducePositionPct() + "%";
                } else if (buyIndex >= 0 && i - buyIndex >= strategyConfig.getMaxHoldingDays()) {
                    rawSellPrice = open; exitReason = "达到最大持有天数";
                }

                if (rawSellPrice != null) {
                    boolean partial = exitReason.contains("减仓");
                    BigDecimal requested = partial ? lotQuantity(quantity.multiply(BigDecimal.valueOf(strategyConfig.getReducePositionPct()))
                            .divide(ONE_HUNDRED, 0, RoundingMode.UP), BigDecimal.ONE, security.getSecurityType()) : quantity;
                    requested = requested.min(quantity);
                    QuantTradeExecutionEngine.Execution execution = tradeExecutionEngine.sell(security, today, signalDate,
                            lastBuyDate, requested, rawSellPrice, form, exitReason);
                    addOrder(result, execution, requested);
                    if (execution.isAccepted()) {
                        BigDecimal soldQuantity = execution.getQuantity();
                        BigDecimal costBasis = positionCost.multiply(soldQuantity).divide(quantity, 8, RoundingMode.HALF_UP);
                        BigDecimal buyFeePart = costBasis.subtract(averageEntryPrice.multiply(soldQuantity)).max(BigDecimal.ZERO);
                        BigDecimal gross = execution.getPrice().multiply(soldQuantity);
                        BigDecimal profit = gross.subtract(execution.getFee()).subtract(costBasis);
                        recordFactorAttribution(factorAttributionMap, openFactorExposureMap, costBasis, positionCost, profit);
                        cash = cash.add(gross.subtract(execution.getFee()));
                        positionCost = positionCost.subtract(costBasis).max(BigDecimal.ZERO);
                        quantity = quantity.subtract(soldQuantity);
                        totalFee = totalFee.add(execution.getFee());
                        result.getTrades().add(buildTrade(signalDate, firstBuyDate, today.getTradeDate(), averageEntryPrice,
                                execution, buyFeePart, costBasis, stopLoss, profit, exitReason));
                        soldToday = true;
                        if (quantity.signum() == 0) {
                            positionCost = BigDecimal.ZERO; averageEntryPrice = BigDecimal.ZERO; stopLoss = null; targetPrice = null;
                            openFactorExposureMap.clear();
                            firstBuyDate = null; lastBuyDate = null; lastExitIndex = i; buyIndex = -1;
                        }
                    }
                }
            }

            if (!soldToday && i - lastExitIndex > strategyConfig.getCooldownDays()
                    && signal.isSufficient() && signal.getScore() >= strategyConfig.getBuyScore() && open != null && open.signum() > 0) {
                BigDecimal estimatedPrice = open.multiply(BigDecimal.ONE.add(form.getSlippageRate()));
                BigDecimal atr = signal.getAtr14() == null ? estimatedPrice.multiply(new BigDecimal("0.03")) : signal.getAtr14();
                BigDecimal plannedStop = estimatedPrice.subtract(atr.multiply(strategyConfig.getAtrStopMultiplier()))
                        .max(estimatedPrice.multiply(new BigDecimal("0.85")));
                QuantTradeExecutionEngine.Execution execution = tradeExecutionEngine.buy(security, today, signalDate,
                        cash, quantity, positionCost, plannedStop, form);
                addOrder(result, execution, null);
                if (execution.isAccepted()) {
                    BigDecimal oldGross = averageEntryPrice.multiply(quantity);
                    BigDecimal amount = execution.getPrice().multiply(execution.getQuantity());
                    BigDecimal newQuantity = quantity.add(execution.getQuantity());
                    mergeFactorExposure(openFactorExposureMap, signal, amount);
                    averageEntryPrice = oldGross.add(amount).divide(newQuantity, 8, RoundingMode.HALF_UP);
                    positionCost = positionCost.add(amount).add(execution.getFee());
                    cash = cash.subtract(amount.add(execution.getFee()));
                    quantity = newQuantity; totalFee = totalFee.add(execution.getFee());
                    stopLoss = plannedStop; targetPrice = execution.getPrice().add(atr.multiply(strategyConfig.getAtrTakeProfitMultiplier()));
                    if (firstBuyDate == null) firstBuyDate = today.getTradeDate();
                    lastBuyDate = today.getTradeDate();
                    if (buyIndex < 0) buyIndex = i;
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
            LocalDate signalDate = quotes.get(Math.max(0, endIndex - 1)).getTradeDate();
            QuantTradeExecutionEngine.Execution execution = tradeExecutionEngine.sell(security, last, signalDate,
                    lastBuyDate, quantity, validClose(last), form, "回测结束平仓");
            addOrder(result, execution, quantity);
            if (execution.isAccepted()) {
                BigDecimal gross = execution.getPrice().multiply(quantity);
                BigDecimal profit = gross.subtract(execution.getFee()).subtract(positionCost);
                recordFactorAttribution(factorAttributionMap, openFactorExposureMap, positionCost, positionCost, profit);
                BigDecimal buyFeePart = positionCost.subtract(averageEntryPrice.multiply(quantity)).max(BigDecimal.ZERO);
                cash = cash.add(gross.subtract(execution.getFee())); totalFee = totalFee.add(execution.getFee());
                result.getTrades().add(buildTrade(signalDate, firstBuyDate, last.getTradeDate(), averageEntryPrice,
                        execution, buyFeePart, positionCost, stopLoss, profit, "回测结束平仓"));
                quantity = BigDecimal.ZERO;
                result.getEquityCurve().get(result.getEquityCurve().size() - 1).setStrategyEquity(money(cash));
                BigDecimal finalDrawdown = cash.subtract(peakEquity).divide(peakEquity, 8, RoundingMode.HALF_UP);
                maxDrawdown = maxDrawdown.min(finalDrawdown);
            }
        }

        BigDecimal finalEquity = cash.add(validClose(quotes.get(endIndex)).multiply(quantity));
        result.setFinalEquity(money(finalEquity));
        result.setTotalReturnPct(percentRatio(finalEquity.subtract(form.getInitialCapital()), form.getInitialCapital()));
        result.setTradingDays(endIndex - startIndex + 1); result.setTradeCount(result.getTrades().size());
        result.setMaxDrawdownPct(maxDrawdown.multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP));
        BigDecimal lastClose = validClose(quotes.get(endIndex));
        result.setBenchmarkReturnPct(percentRatio(lastClose.subtract(benchmarkBase), benchmarkBase));
        long calendarDays = Math.max(1, ChronoUnit.DAYS.between(result.getStartDate(), result.getEndDate()));
        double annualized = Math.pow(finalEquity.divide(form.getInitialCapital(), 10, RoundingMode.HALF_UP).doubleValue(), 365.0 / calendarDays) - 1;
        result.setAnnualizedReturnPct(BigDecimal.valueOf(annualized * 100).setScale(2, RoundingMode.HALF_UP));
        result.setTotalFee(money(totalFee));
        result.setCorporateActionCount(corporateActionCount);
        result.setCorporateActionCashAmount(money(corporateActionCashAmount));
        result.setCorporateActionShareDelta(corporateActionShareDelta);
        result.setCorporateActionNote(resolveCorporateActionNote(adjustType, corporateActionNote));
        populateBacktestRiskMetrics(result);
        result.getFactorAttributions().addAll(buildFactorAttributions(factorAttributionMap, finalEquity.subtract(form.getInitialCapital())));
        return result;
    }

    private void mergeFactorExposure(Map<String, FactorExposure> openMap, QuantDecisionEngine.Metrics signal, BigDecimal entryAmount) {
        if (signal == null || signal.getFactors() == null || entryAmount == null || entryAmount.signum() <= 0) return;
        for (FactorScoreVO factor : signal.getFactors()) {
            if (factor.getScore() == null || factor.getScore() <= 0 || factor.getMaxScore() == null || factor.getMaxScore() <= 0) continue;
            FactorExposure exposure = openMap.computeIfAbsent(factor.getFactorCode(), key -> new FactorExposure(factor.getFactorCode(), factor.getFactorName()));
            exposure.entryAmount = exposure.entryAmount.add(entryAmount);
            exposure.scoreAmount = exposure.scoreAmount.add(BigDecimal.valueOf(factor.getScore()).multiply(entryAmount));
        }
    }

    private void recordFactorAttribution(Map<String, FactorAttributionAccumulator> attributionMap,
                                         Map<String, FactorExposure> openMap,
                                         BigDecimal soldCostBasis,
                                         BigDecimal positionCostBeforeSale,
                                         BigDecimal profit) {
        if (openMap.isEmpty() || soldCostBasis == null || soldCostBasis.signum() <= 0 || profit == null) return;
        Map<String, BigDecimal> avgScoreMap = new HashMap<>();
        BigDecimal scoreSum = BigDecimal.ZERO;
        for (FactorExposure exposure : openMap.values()) {
            BigDecimal avgScore = exposure.averageScore();
            if (avgScore.signum() <= 0) continue;
            avgScoreMap.put(exposure.factorCode, avgScore);
            scoreSum = scoreSum.add(avgScore);
        }
        if (avgScoreMap.isEmpty()) return;
        BigDecimal reduceRatio = positionCostBeforeSale == null || positionCostBeforeSale.signum() <= 0
                ? BigDecimal.ONE : soldCostBasis.divide(positionCostBeforeSale, 8, RoundingMode.HALF_UP).min(BigDecimal.ONE).max(BigDecimal.ZERO);
        int activeCount = avgScoreMap.size();
        for (FactorExposure exposure : openMap.values()) {
            BigDecimal avgScore = avgScoreMap.get(exposure.factorCode);
            if (avgScore == null) continue;
            BigDecimal share = scoreSum.signum() == 0 ? BigDecimal.ONE.divide(BigDecimal.valueOf(activeCount), 8, RoundingMode.HALF_UP)
                    : avgScore.divide(scoreSum, 8, RoundingMode.HALF_UP);
            BigDecimal partProfit = profit.multiply(share);
            BigDecimal partCost = soldCostBasis.multiply(share);
            FactorAttributionAccumulator accumulator = attributionMap.computeIfAbsent(exposure.factorCode,
                    key -> new FactorAttributionAccumulator(exposure.factorCode, exposure.factorName));
            accumulator.record(avgScore, partCost, partProfit);
        }
        for (FactorExposure exposure : openMap.values()) {
            exposure.entryAmount = exposure.entryAmount.subtract(exposure.entryAmount.multiply(reduceRatio)).max(BigDecimal.ZERO);
            exposure.scoreAmount = exposure.scoreAmount.subtract(exposure.scoreAmount.multiply(reduceRatio)).max(BigDecimal.ZERO);
        }
        openMap.entrySet().removeIf(entry -> entry.getValue().entryAmount.compareTo(new BigDecimal("0.0001")) <= 0);
    }

    private List<BacktestFactorAttributionVO> buildFactorAttributions(Map<String, FactorAttributionAccumulator> attributionMap,
                                                                      BigDecimal totalProfit) {
        if (attributionMap.isEmpty()) return Collections.emptyList();
        BigDecimal denominator = totalProfit == null ? BigDecimal.ZERO : totalProfit.abs();
        return attributionMap.values().stream()
                .sorted((left, right) -> right.profitAmount.abs().compareTo(left.profitAmount.abs()))
                .map(item -> item.toVO(denominator))
                .collect(Collectors.toList());
    }
    private void addOrder(BacktestResultVO result, QuantTradeExecutionEngine.Execution execution, BigDecimal requested) {
        BacktestOrderVO order = new BacktestOrderVO();
        order.setSignalDate(execution.getSignalDate()); order.setOrderDate(execution.getOrderDate()); order.setSide(execution.getSide());
        order.setStatus(execution.isAccepted() ? (execution.isPartial() ? "PARTIAL_FILLED" : "FILLED") : "FAILED");
        order.setRequestedQuantity(requested == null ? execution.getQuantity() : requested);
        order.setFilledQuantity(execution.isAccepted() ? execution.getQuantity() : BigDecimal.ZERO);
        order.setFillPrice(execution.isAccepted() ? price(execution.getPrice()) : null);
        order.setFee(execution.isAccepted() ? money(execution.getFee()) : BigDecimal.ZERO);
        order.setReason(execution.getReason());
        result.getOrders().add(order);
    }

    private BacktestTradeVO buildTrade(LocalDate signalDate, LocalDate buyDate, LocalDate sellDate,
                                       BigDecimal averageEntryPrice, QuantTradeExecutionEngine.Execution execution,
                                       BigDecimal buyFee, BigDecimal costBasis, BigDecimal stopLoss,
                                       BigDecimal profit, String reason) {
        BacktestTradeVO trade = new BacktestTradeVO();
        trade.setSignalDate(signalDate); trade.setBuyDate(buyDate); trade.setBuyPrice(price(averageEntryPrice));
        trade.setSellDate(sellDate); trade.setSellPrice(price(execution.getPrice())); trade.setQuantity(execution.getQuantity());
        trade.setBuyFee(money(buyFee)); trade.setSellFee(money(execution.getFee()));
        trade.setTotalFee(money(buyFee.add(execution.getFee()))); trade.setCostBasis(money(costBasis));
        trade.setStopLoss(price(stopLoss));
        trade.setPlannedRiskAmount(money(stopLoss == null ? BigDecimal.ZERO
                : averageEntryPrice.subtract(stopLoss).max(BigDecimal.ZERO).multiply(execution.getQuantity())));
        trade.setHoldingDays((int) Math.max(1, ChronoUnit.DAYS.between(buyDate, sellDate)));
        trade.setProfitAmount(money(profit)); trade.setReturnPct(percentRatio(profit, costBasis)); trade.setExitReason(reason);
        return trade;
    }

    private void populateBacktestRiskMetrics(BacktestResultVO result) {
        int wins = 0, losses = 0, currentLosses = 0, maxLosses = 0;
        long holdingDays = 0;
        BigDecimal grossProfit = BigDecimal.ZERO, grossLoss = BigDecimal.ZERO;
        for (BacktestTradeVO trade : result.getTrades()) {
            holdingDays += trade.getHoldingDays() == null ? 0 : trade.getHoldingDays();
            if (trade.getProfitAmount().signum() > 0) {
                wins++; currentLosses = 0; grossProfit = grossProfit.add(trade.getProfitAmount());
            } else if (trade.getProfitAmount().signum() < 0) {
                losses++; currentLosses++; maxLosses = Math.max(maxLosses, currentLosses); grossLoss = grossLoss.add(trade.getProfitAmount().abs());
            } else {
                currentLosses = 0;
            }
        }
        int tradeCount = result.getTrades().size();
        result.setWinRatePct(tradeCount == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(wins * 100L).divide(BigDecimal.valueOf(tradeCount), 2, RoundingMode.HALF_UP));
        result.setProfitFactor(grossLoss.signum() == 0 ? null
                : grossProfit.divide(grossLoss, 2, RoundingMode.HALF_UP));
        BigDecimal averageWin = wins == 0 ? BigDecimal.ZERO : grossProfit.divide(BigDecimal.valueOf(wins), 8, RoundingMode.HALF_UP);
        BigDecimal averageLoss = losses == 0 ? BigDecimal.ZERO : grossLoss.divide(BigDecimal.valueOf(losses), 8, RoundingMode.HALF_UP);
        result.setPayoffRatio(averageLoss.signum() == 0 ? null
                : averageWin.divide(averageLoss, 2, RoundingMode.HALF_UP));
        result.setAverageHoldingDays(tradeCount == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(holdingDays).divide(BigDecimal.valueOf(tradeCount), 2, RoundingMode.HALF_UP));
        result.setConsecutiveLossCount(maxLosses);
        result.setFailedOrderCount((int) result.getOrders().stream().filter(item -> "FAILED".equals(item.getStatus())).count());
        result.setPartialOrderCount((int) result.getOrders().stream().filter(item -> "PARTIAL_FILLED".equals(item.getStatus())).count());
        result.setCancelledOrderCount((int) result.getOrders().stream().filter(item -> "CANCELLED".equals(item.getStatus())).count());
        result.setFailedOrderStats(orderReasonStats(result.getOrders(), "FAILED"));
        result.setPartialOrderStats(orderReasonStats(result.getOrders(), "PARTIAL_FILLED"));
        result.setSharpeRatio(calculateSharpe(result.getEquityCurve()));
        BigDecimal drawdown = result.getMaxDrawdownPct() == null ? BigDecimal.ZERO : result.getMaxDrawdownPct().abs();
        result.setCalmarRatio(drawdown.signum() == 0 ? BigDecimal.ZERO
                : result.getAnnualizedReturnPct().divide(drawdown, 2, RoundingMode.HALF_UP));
    }


    private List<OrderReasonStatVO> orderReasonStats(List<BacktestOrderVO> orders, String status) {
        Map<String, Integer> grouped = new HashMap<>();
        for (BacktestOrderVO order : orders) {
            if (!status.equals(order.getStatus())) continue;
            String reason = normalizeOrderReason(order.getReason());
            grouped.put(reason, grouped.getOrDefault(reason, 0) + 1);
        }
        return grouped.entrySet().stream()
                .sorted((left, right) -> right.getValue().compareTo(left.getValue()))
                .map(entry -> {
                    OrderReasonStatVO item = new OrderReasonStatVO();
                    item.setStatus(status); item.setReason(entry.getKey()); item.setCount(entry.getValue());
                    return item;
                }).collect(Collectors.toList());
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
    private BigDecimal calculateSharpe(List<BacktestPointVO> curve) {
        if (curve.size() < 3) return BigDecimal.ZERO;
        List<Double> returns = new ArrayList<>();
        for (int i = 1; i < curve.size(); i++) {
            BigDecimal previous = curve.get(i - 1).getStrategyEquity();
            BigDecimal current = curve.get(i).getStrategyEquity();
            if (previous != null && current != null && previous.signum() > 0) {
                returns.add(current.divide(previous, 10, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).doubleValue());
            }
        }
        if (returns.size() < 2) return BigDecimal.ZERO;
        double mean = returns.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double variance = returns.stream().mapToDouble(value -> Math.pow(value - mean, 2)).sum() / (returns.size() - 1);
        if (variance <= 0) return BigDecimal.ZERO;
        return BigDecimal.valueOf(mean / Math.sqrt(variance) * Math.sqrt(252)).setScale(2, RoundingMode.HALF_UP);
    }

    private void populateDecision(StockDecisionVO result, QuantSecurityEntity security, LocalDate quoteDate,
                                  QuantDecisionEngine.Metrics metrics, QuantPositionEntity position,
                                  QuantPortfolioSettingEntity setting, BigDecimal currentPrice) {
        result.setQuoteDate(quoteDate);
        result.setRecommendationValidThrough(quoteDate);
        result.setAnalyzedTime(LocalDateTime.now());
        result.setCurrentPrice(price(currentPrice));
        result.setDataSufficient(metrics.isSufficient());
        result.setDataNote("基于前复权日K的5-20个交易日波段研究，不构成投资建议");
        result.setBuyAllowed(true);
        result.setRiskGateStatus("OPEN");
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
        QuantFactorConfigEntity strategyConfig = factorConfigService.getConfig();
        BigDecimal atr = metrics.getAtr14() == null ? currentPrice.multiply(new BigDecimal("0.03")) : metrics.getAtr14();
        BigDecimal stopPrice = currentPrice.subtract(atr.multiply(strategyConfig.getAtrStopMultiplier()))
                .max(currentPrice.multiply(new BigDecimal("0.85")));
        BigDecimal riskBudgetPct = setting.getRiskBudgetPct() == null ? BigDecimal.ONE : setting.getRiskBudgetPct();
        BigDecimal riskPerShare = currentPrice.subtract(stopPrice);
        BigDecimal riskPositionCapPct = riskPerShare.signum() == 0 ? BigDecimal.ZERO
                : riskBudgetPct.multiply(currentPrice).divide(riskPerShare, 2, RoundingMode.DOWN);
        BigDecimal recommendedPositionPct = recommendedPositionPct(metrics.getScore(), setting)
                .min(riskPositionCapPct).min(setting.getMaxTotalPositionPct()).min(setting.getMaxSinglePositionPct());
        String action = resolveAction(metrics.getScore(), held, positionPct, setting.getMaxSinglePositionPct(), strategyConfig);
        if ("ADD".equals(action) && positionPct.compareTo(recommendedPositionPct) >= 0) {
            action = "HOLD";
        }
        result.setAction(action);
        result.setModelAction(action);
        result.setActionLabel(actionLabel(action));
        result.setConfidence(resolveConfidence(metrics.getScore()));
        result.setEntryLow(price(currentPrice.subtract(atr.multiply(new BigDecimal("0.50")))));
        result.setEntryHigh(price(currentPrice.add(atr.multiply(new BigDecimal("0.25")))));
        result.setStopLoss(price(stopPrice));
        result.setTargetPrice1(price(currentPrice.add(atr.multiply(new BigDecimal("2")))));
        result.setTargetPrice2(price(currentPrice.add(atr.multiply(strategyConfig.getAtrTakeProfitMultiplier()))));
        result.setRecommendedPositionPct(recommendedPositionPct);
        populatePositionPlan(result, action, security, position, setting, currentPrice, recommendedPositionPct);

        result.getReasons().add("综合评分" + metrics.getScore() + "分，当前结论为“" + result.getActionLabel() + "”");
        result.getReasons().add("趋势得分" + factorScore(metrics, "TREND") + "/30，动量得分" + factorScore(metrics, "MOMENTUM") + "/20");
        result.getReasons().add("建议仓位已受单笔风险预算" + riskBudgetPct.stripTrailingZeros().toPlainString()
                + "%及总/单只仓位上限共同约束");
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

    private void populatePositionPlan(StockDecisionVO result, String action, QuantSecurityEntity security,
                                      QuantPositionEntity position, QuantPortfolioSettingEntity setting,
                                      BigDecimal currentPrice, BigDecimal modelPositionPct) {
        BigDecimal currentQuantity = position == null || position.getQuantity() == null ? BigDecimal.ZERO : position.getQuantity();
        BigDecimal currentAmount = currentPrice.multiply(currentQuantity);
        BigDecimal targetPositionPct = result.getPositionPct() == null ? BigDecimal.ZERO : result.getPositionPct();
        BigDecimal tradeQuantity = BigDecimal.ZERO;
        String tradeSide = "NONE";
        String description;

        if ("BUY".equals(action) || "ADD".equals(action)) {
            targetPositionPct = modelPositionPct.max(targetPositionPct).min(setting.getMaxSinglePositionPct());
            BigDecimal targetAmount = setting.getTotalCapital().multiply(targetPositionPct).divide(ONE_HUNDRED, 8, RoundingMode.HALF_UP);
            BigDecimal buyAmount = targetAmount.subtract(currentAmount).max(BigDecimal.ZERO);
            tradeQuantity = lotQuantity(buyAmount, currentPrice, security.getSecurityType());
            tradeSide = tradeQuantity.signum() > 0 ? "BUY" : "NONE";
            description = "BUY".equals(action) ? "参考买入至目标仓位，后续信号继续增强时再重新评估" : "参考补足至目标仓位，不按原持仓固定倍数盲目加仓";
        } else if ("REDUCE".equals(action)) {
            BigDecimal available = position.getAvailableQuantity() == null ? currentQuantity : position.getAvailableQuantity().min(currentQuantity);
            BigDecimal reduceRatio = BigDecimal.valueOf(factorConfigService.getConfig().getReducePositionPct())
                    .divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP);
            tradeQuantity = partialSellQuantity(currentQuantity.multiply(reduceRatio), available, security.getSecurityType());
            tradeSide = tradeQuantity.signum() > 0 ? "SELL" : "NONE";
            BigDecimal remaining = currentQuantity.subtract(tradeQuantity);
            targetPositionPct = percentRatio(currentPrice.multiply(remaining), setting.getTotalCapital());
            description = "参考卖出当前持仓的" + factorConfigService.getConfig().getReducePositionPct() + "% ，保留底仓继续观察";
        } else if ("SELL".equals(action)) {
            BigDecimal available = position.getAvailableQuantity() == null ? currentQuantity : position.getAvailableQuantity().min(currentQuantity);
            tradeQuantity = available.max(BigDecimal.ZERO);
            tradeSide = tradeQuantity.signum() > 0 ? "SELL" : "NONE";
            BigDecimal remaining = currentQuantity.subtract(tradeQuantity);
            targetPositionPct = percentRatio(currentPrice.multiply(remaining), setting.getTotalCapital());
            description = remaining.signum() == 0 ? "信号已转弱，参考清仓，不保留底仓" : "信号已转弱，先卖出当前可卖数量；剩余部分待可卖后再处理";
        } else {
            description = "HOLD".equals(action) ? "本次不交易，维持当前持仓" : "当前不建立仓位，继续等待信号";
        }

        BigDecimal tradeAmount = currentPrice.multiply(tradeQuantity);
        BigDecimal remainingQuantity = "BUY".equals(tradeSide) ? currentQuantity.add(tradeQuantity)
                : "SELL".equals(tradeSide) ? currentQuantity.subtract(tradeQuantity) : currentQuantity;
        result.setTargetPositionPct(targetPositionPct.setScale(2, RoundingMode.HALF_UP));
        result.setTradeSide(tradeSide);
        result.setRecommendedTradeQuantity(tradeQuantity.stripTrailingZeros());
        result.setRecommendedTradeAmount(money(tradeAmount));
        result.setOperationRatioPct("SELL".equals(tradeSide) ? percentRatio(tradeQuantity, currentQuantity)
                : "BUY".equals(tradeSide) && currentQuantity.signum() > 0 ? percentRatio(tradeQuantity, currentQuantity) : targetPositionPct);
        result.setEstimatedRemainingQuantity(remainingQuantity.stripTrailingZeros());
        result.setEstimatedRemainingAmount(money(currentPrice.multiply(remainingQuantity)));
        result.setPositionPlanDescription(description);
    }

    private BigDecimal partialSellQuantity(BigDecimal desired, BigDecimal available, String securityType) {
        BigDecimal result = desired.min(available).max(BigDecimal.ZERO);
        if ("STOCK".equalsIgnoreCase(securityType) || "ETF".equalsIgnoreCase(securityType)) {
            BigDecimal rounded = result.divide(new BigDecimal("100"), 0, RoundingMode.DOWN).multiply(new BigDecimal("100"));
            return rounded.signum() > 0 ? rounded : result.setScale(0, RoundingMode.DOWN);
        }
        return result.setScale(4, RoundingMode.DOWN);
    }

    public String resolveAction(int score, boolean held, BigDecimal positionPct, BigDecimal maxSinglePositionPct,
                                QuantFactorConfigEntity config) {
        if (held) {
            if (score >= config.getBuyScore()) {
                return positionPct != null && maxSinglePositionPct != null && positionPct.compareTo(maxSinglePositionPct) >= 0 ? "HOLD" : "ADD";
            }
            if (score >= config.getHoldScore()) return "HOLD";
            if (score >= config.getSellScore()) return "REDUCE";
            return "SELL";
        }
        if (score >= config.getBuyScore()) return "BUY";
        return "WAIT";
    }

    /** 保留原有调用方式，默认阈值与初始策略配置一致。 */
    public String resolveAction(int score, boolean held, BigDecimal positionPct, BigDecimal maxSinglePositionPct) {
        QuantFactorConfigEntity defaults = new QuantFactorConfigEntity();
        defaults.setBuyScore(75);
        defaults.setHoldScore(60);
        defaults.setSellScore(45);
        return resolveAction(score, held, positionPct, maxSinglePositionPct, defaults);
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

    private PriceFreshnessResult resolveCurrentPrice(QuantSecurityEntity security, List<QuantDailyQuoteEntity> quotes, boolean forceRefresh) {
        BigDecimal latestClose = validClose(quotes.get(quotes.size() - 1));
        Map<Long, RealtimeQuoteVO> quoteMap = loadRealtimeQuoteMap(Collections.singletonList(security), forceRefresh);
        RealtimeQuoteVO realtime = quoteMap.get(security.getSecurityId());
        if (realtime == null) {
            return new PriceFreshnessResult(latestClose, forceRefresh,
                    forceRefresh ? "实时行情暂不可用，已回退最近正式收盘价，禁止新增买入参考" : null);
        }
        boolean marketOpen = QuantMarketSession.isContinuousTrading(realtime.getSession());
        boolean strictFreshness = forceRefresh || marketOpen;
        if (realtime.getLastPrice() == null || realtime.getLastPrice().signum() <= 0) {
            return new PriceFreshnessResult(latestClose, strictFreshness, "实时行情价格无效，已回退最近正式收盘价，禁止新增买入参考");
        }
        if (Boolean.TRUE.equals(realtime.getDelayedFlag())) {
            return new PriceFreshnessResult(realtime.getLastPrice(), strictFreshness, "实时行情已延迟，禁止新增买入参考；减仓、止损和退出信号仍保留");
        }
        return new PriceFreshnessResult(realtime.getLastPrice(), false, null);
    }

    private void applyDataFreshnessBuyGate(StockDecisionVO result, PriceFreshnessResult priceResult) {
        if (priceResult == null || !priceResult.isBuyGateBlocked() || !("BUY".equals(result.getAction()) || "ADD".equals(result.getAction()))) return;
        String reason = priceResult.getNote() == null ? "行情新鲜度不合格，禁止新增买入参考" : priceResult.getNote();
        boolean held = Boolean.TRUE.equals(result.getHeldFlag());
        result.setAction(held ? "HOLD" : "WAIT");
        result.setActionLabel(held ? "继续持有" : "暂时观望");
        result.setTradeSide("NONE");
        result.setRecommendedTradeQuantity(BigDecimal.ZERO);
        result.setRecommendedTradeAmount(BigDecimal.ZERO);
        result.setOperationRatioPct(BigDecimal.ZERO);
        result.setTargetPositionPct(result.getPositionPct() == null ? BigDecimal.ZERO : result.getPositionPct());
        BigDecimal currentQuantity = result.getQuantity() == null ? BigDecimal.ZERO : result.getQuantity();
        result.setEstimatedRemainingQuantity(currentQuantity.stripTrailingZeros());
        result.setEstimatedRemainingAmount(money((result.getCurrentPrice() == null ? BigDecimal.ZERO : result.getCurrentPrice()).multiply(currentQuantity)));
        result.setPositionPlanDescription(reason + "；本次不新增仓位，风险退出动作不受该门禁影响");
        result.setDataNote(appendNote(result.getDataNote(), reason));
        result.setBuyAllowed(false);
        result.setRiskGateStatus("BLOCKED");
        result.setBuyBlockReason(reason);
        result.getRiskGateReasons().add(reason);
        result.getExclusionReasons().add(reason);
        result.getDegradationReasons().add("模型动作" + result.getModelAction() + "因行情新鲜度门禁降级为" + result.getAction());
        result.getRisks().add(0, reason);
    }

    private BigDecimal resolveCurrentTotalPositionAmount(Long employeeId, Long currentSecurityId, BigDecimal currentPrice) {
        BigDecimal total = BigDecimal.ZERO;
        for (QuantPositionEntity position : listOwnedPositions(employeeId)) {
            BigDecimal price = currentSecurityId != null && currentSecurityId.equals(position.getSecurityId())
                    ? currentPrice : latestClose(position.getSecurityId());
            if (price == null || price.signum() <= 0) {
                total = total.add(resolvePositionAmount(position));
            } else {
                total = total.add(price.multiply(position.getQuantity()));
            }
        }
        return money(total);
    }

    private BigDecimal resolveSecurityPositionAmount(StockDecisionVO result) {
        if (result == null || result.getCurrentPrice() == null || result.getQuantity() == null) return BigDecimal.ZERO;
        return money(result.getCurrentPrice().multiply(result.getQuantity()));
    }

    private BigDecimal resolvePlannedRiskAmount(StockDecisionVO result) {
        if (result == null || result.getCurrentPrice() == null || result.getStopLoss() == null
                || result.getRecommendedTradeQuantity() == null) return BigDecimal.ZERO;
        return money(result.getCurrentPrice().subtract(result.getStopLoss()).max(BigDecimal.ZERO)
                .multiply(result.getRecommendedTradeQuantity()));
    }
    private String appendNote(String original, String note) {
        if (note == null || note.trim().isEmpty()) return original;
        if (original == null || original.trim().isEmpty()) return note;
        if (original.contains(note)) return original;
        return original + "；" + note;
    }

    private List<QuantDailyQuoteEntity> loadDailyQuotes(Long securityId) {
        return loadDailyQuotes(securityId, ADJUST_FORWARD);
    }

    private List<QuantDailyQuoteEntity> loadDailyQuotes(Long securityId, String adjustType) {
        return dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, securityId)
                .eq(QuantDailyQuoteEntity::getAdjustType, normalizeAdjustType(adjustType))
                .le(QuantDailyQuoteEntity::getTradeDate, quantDataQualityService.completedDailyKCutoffDate())
                .orderByAsc(QuantDailyQuoteEntity::getTradeDate));
    }

    private List<QuantCorporateActionEntity> loadCorporateActions(Long securityId, LocalDate startDate, LocalDate endDate,
                                                                  String adjustType) {
        if (!corporateActionBacktestService.enabledForAdjustType(adjustType)) return Collections.emptyList();
        return corporateActionDao.selectBySecurityIdsAndExDateRange(Collections.singletonList(securityId), startDate, endDate);
    }

    private String normalizeAdjustType(String adjustType) {
        if ("forward_additive".equalsIgnoreCase(adjustType) || "none".equalsIgnoreCase(adjustType)) return adjustType.toLowerCase();
        return ADJUST_FORWARD;
    }

    private String adjustTypeName(String adjustType) {
        if ("none".equalsIgnoreCase(adjustType)) return "不复权+企业行为";
        if ("forward_additive".equalsIgnoreCase(adjustType)) return "差值前复权";
        return "前复权";
    }

    private String resolveCorporateActionNote(String adjustType, StringBuilder note) {
        if (!corporateActionBacktestService.enabledForAdjustType(adjustType)) {
            return "当前使用" + adjustTypeName(adjustType) + "价格序列，分红送转已体现在价格口径中，回测不重复叠加企业行为。";
        }
        if (note.length() == 0) return "当前使用不复权价格序列，回测区间内未匹配到企业行为事件。";
        return note.length() > 500 ? note.substring(0, 500) : note.toString();
    }

    private void appendCorporateActionNote(StringBuilder builder, LocalDate tradeDate, String note) {
        if (note == null || note.trim().isEmpty()) return;
        if (builder.length() > 0) builder.append("；");
        builder.append(tradeDate).append(" ").append(note);
    }

    private BigDecimal latestClose(Long securityId) {
        List<QuantDailyQuoteEntity> list = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, securityId)
                .eq(QuantDailyQuoteEntity::getAdjustType, ADJUST_FORWARD)
                .le(QuantDailyQuoteEntity::getTradeDate, quantDataQualityService.completedDailyKCutoffDate())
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
        setting.setRiskBudgetPct(BigDecimal.ONE);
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

    private LocalDate normalizeCompletedDailyEndDate(LocalDate requestedEnd) {
        LocalDate cutoffDate = quantDataQualityService.completedDailyKCutoffDate();
        if (requestedEnd == null || requestedEnd.isAfter(cutoffDate)) return cutoffDate;
        return requestedEnd;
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

    private static class FactorExposure {
        private final String factorCode;
        private final String factorName;
        private BigDecimal entryAmount = BigDecimal.ZERO;
        private BigDecimal scoreAmount = BigDecimal.ZERO;

        private FactorExposure(String factorCode, String factorName) {
            this.factorCode = factorCode;
            this.factorName = factorName;
        }

        private BigDecimal averageScore() {
            if (entryAmount == null || entryAmount.signum() <= 0) return BigDecimal.ZERO;
            return scoreAmount.divide(entryAmount, 6, RoundingMode.HALF_UP);
        }
    }

    private class FactorAttributionAccumulator {
        private final String factorCode;
        private final String factorName;
        private int tradeCount;
        private BigDecimal scoreSum = BigDecimal.ZERO;
        private BigDecimal costBasis = BigDecimal.ZERO;
        private BigDecimal profitAmount = BigDecimal.ZERO;

        private FactorAttributionAccumulator(String factorCode, String factorName) {
            this.factorCode = factorCode;
            this.factorName = factorName;
        }

        private void record(BigDecimal avgScore, BigDecimal cost, BigDecimal profit) {
            tradeCount++;
            scoreSum = scoreSum.add(avgScore == null ? BigDecimal.ZERO : avgScore);
            costBasis = costBasis.add(cost == null ? BigDecimal.ZERO : cost);
            profitAmount = profitAmount.add(profit == null ? BigDecimal.ZERO : profit);
        }

        private BacktestFactorAttributionVO toVO(BigDecimal totalProfitAbs) {
            BacktestFactorAttributionVO vo = new BacktestFactorAttributionVO();
            vo.setFactorCode(factorCode);
            vo.setFactorName(factorName);
            vo.setTradeCount(tradeCount);
            vo.setAvgEntryScore(tradeCount == 0 ? BigDecimal.ZERO : scoreSum.divide(BigDecimal.valueOf(tradeCount), 2, RoundingMode.HALF_UP));
            vo.setProfitAmount(money(profitAmount));
            vo.setProfitPct(percentRatio(profitAmount, costBasis));
            vo.setContributionPct(totalProfitAbs == null || totalProfitAbs.signum() == 0 ? BigDecimal.ZERO
                    : profitAmount.multiply(ONE_HUNDRED).divide(totalProfitAbs, 2, RoundingMode.HALF_UP));
            vo.setConclusion(profitAmount.signum() > 0 ? "正贡献" : profitAmount.signum() < 0 ? "负贡献" : "贡献中性");
            return vo;
        }
    }
    private static class PriceFreshnessResult {
        private final BigDecimal price;
        private final boolean buyGateBlocked;
        private final String note;

        private PriceFreshnessResult(BigDecimal price, boolean buyGateBlocked, String note) {
            this.price = price;
            this.buyGateBlocked = buyGateBlocked;
            this.note = note;
        }

        private BigDecimal getPrice() { return price; }
        private boolean isBuyGateBlocked() { return buyGateBlocked; }
        private String getNote() { return note; }
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
