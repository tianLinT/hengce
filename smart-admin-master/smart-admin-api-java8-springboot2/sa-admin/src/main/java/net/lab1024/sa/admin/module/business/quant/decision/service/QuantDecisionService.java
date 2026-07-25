package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioSettingDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPositionDao;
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
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestTradeVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BatchBacktestItemVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BatchBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioOverviewVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioSettingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PositionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.SegmentedBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StrategyAdjustmentSuggestionVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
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
    private QuantSecurityDao quantSecurityDao;
    @Resource
    private QuantMarketService marketService;
    @Resource
    private QuantDecisionEngine decisionEngine;
    @Resource
    private QuantFactorConfigService factorConfigService;
    @Resource
    private QuantStrategyVersionService quantStrategyVersionService;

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

    public ResponseDTO<BatchBacktestResultVO> batchBacktest(BatchBacktestForm form) {
        if (form.getStartDate() != null && form.getEndDate() != null && form.getStartDate().isAfter(form.getEndDate())) {
            return ResponseDTO.userErrorParam("开始日期不能晚于结束日期");
        }
        String securityType = form.getSecurityType() == null ? "ALL" : form.getSecurityType();
        QuantFactorConfigEntity backtestConfig = quantStrategyVersionService.getConfig(form.getStrategyVersionId());
        if (backtestConfig == null) return ResponseDTO.userErrorParam("所选策略版本不存在");
        List<QuantSecurityEntity> securities = quantSecurityDao.selectBacktestSecurities(securityType, form.getLimit());
        BatchBacktestResultVO batch = new BatchBacktestResultVO();
        batch.setTestedCount(securities.size());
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
        singleForm.setEndDate(form.getEndDate());
        singleForm.setInitialCapital(form.getInitialCapital());
        singleForm.setCommissionRate(form.getCommissionRate());
        singleForm.setStampDutyRate(form.getStampDutyRate());
        singleForm.setSlippageRate(form.getSlippageRate());
        for (QuantSecurityEntity security : securities) {
            try {
                List<QuantDailyQuoteEntity> quotes = loadDailyQuotes(security.getSecurityId());
                int startIndex = Math.max(60, findStartIndex(quotes, form.getStartDate()));
                if (form.getStartDate() == null) {
                    startIndex = Math.max(60, quotes.size() - 250);
                }
                int endIndex = findEndIndex(quotes, form.getEndDate());
                if (quotes.size() < 61 || startIndex > endIndex) {
                    continue;
                }
                singleForm.setSecurityId(security.getSecurityId());
                BacktestResultVO result = runBacktest(security, quotes, startIndex, endIndex, singleForm, backtestConfig);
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
        batch.setProfitFactor(grossLoss.signum() == 0 ? (grossProfit.signum() > 0 ? new BigDecimal("999") : BigDecimal.ZERO)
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
        buildAdjustmentSuggestions(batch, backtestConfig);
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
        target.setStartDate(startDate); target.setEndDate(endDate);
        target.setInitialCapital(source.getInitialCapital());
        target.setCommissionRate(source.getCommissionRate());
        target.setStampDutyRate(source.getStampDutyRate());
        target.setSlippageRate(source.getSlippageRate());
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

    private void buildAdjustmentSuggestions(BatchBacktestResultVO result, QuantFactorConfigEntity config) {
        if (Boolean.TRUE.equals(result.getQualified())) return;
        if (result.getSuccessCount() < 100) {
            addSuggestion(result, "有效样本不足", "当前只有" + result.getSuccessCount() + "只标的成功回测，无法可靠判断参数优劣。",
                    Collections.singletonList("先完整同步日K，并把最多标的提高到至少100只"), "提高评价可信度，暂不建议修改策略参数", null);
        }
        if (result.getAverageMaxDrawdownPct().abs().compareTo(new BigDecimal("15")) > 0) {
            int riskDelta = Math.max(0, Math.min(5, Math.min(40 - config.getRiskWeight(), config.getMomentumWeight())));
            int riskTarget = config.getRiskWeight() + riskDelta;
            int momentumTarget = config.getMomentumWeight() - riskDelta;
            int holdingTarget = Math.max(5, config.getMaxHoldingDays() - 5);
            List<String> changes = new ArrayList<>();
            changes.add("风险权重 " + config.getRiskWeight() + " -> " + riskTarget);
            changes.add("动量权重 " + config.getMomentumWeight() + " -> " + momentumTarget);
            changes.add("最大持有天数 " + config.getMaxHoldingDays() + " -> " + holdingTarget);
            QuantFactorConfigEntity proposed = copyConfig(config);
            proposed.setRiskWeight(riskTarget);
            proposed.setMomentumWeight(momentumTarget);
            proposed.setMaxHoldingDays(holdingTarget);
            addSuggestion(result, "回撤偏大", "平均最大回撤为" + result.getAverageMaxDrawdownPct() + "% ，超过15%参考线。",
                    changes, "减少高波动和弱趋势持仓；调整后仍需检查收益是否被过度压低", proposed);
        }
        if (result.getProfitableRatePct().compareTo(new BigDecimal("55")) < 0
                || result.getMedianStrategyReturnPct().signum() <= 0) {
            int buyTarget = Math.min(90, config.getBuyScore() + 3);
            int trendDelta = Math.max(0, Math.min(5, Math.min(50 - config.getTrendWeight(), config.getVolumeWeight())));
            int trendTarget = config.getTrendWeight() + trendDelta;
            int volumeTarget = config.getVolumeWeight() - trendDelta;
            List<String> changes = new ArrayList<>();
            changes.add("买入分数 " + config.getBuyScore() + " -> " + buyTarget);
            changes.add("趋势权重 " + config.getTrendWeight() + " -> " + trendTarget);
            changes.add("量价权重 " + config.getVolumeWeight() + " -> " + volumeTarget);
            QuantFactorConfigEntity proposed = copyConfig(config);
            proposed.setBuyScore(buyTarget);
            proposed.setTrendWeight(trendTarget);
            proposed.setVolumeWeight(volumeTarget);
            addSuggestion(result, "盈利稳定性不足", "盈利比例为" + result.getProfitableRatePct() + "% ，收益中位数为" + result.getMedianStrategyReturnPct() + "% 。",
                    changes, "收紧入场并加强趋势确认，减少弱信号交易", proposed);
        }
        if (result.getOutperformRatePct().compareTo(new BigDecimal("60")) < 0
                || result.getAverageExcessReturnPct().signum() <= 0) {
            int relativeTrendDelta = Math.max(0, Math.min(5, Math.min(50 - config.getTrendWeight(), config.getMomentumWeight())));
            int relativeStabilityDelta = Math.max(0, Math.min(5, Math.min(35 - config.getStabilityWeight(), config.getVolumeWeight())));
            int trendTarget = config.getTrendWeight() + relativeTrendDelta;
            int stabilityTarget = config.getStabilityWeight() + relativeStabilityDelta;
            int momentumTarget = config.getMomentumWeight() - relativeTrendDelta;
            int volumeTarget = config.getVolumeWeight() - relativeStabilityDelta;
            List<String> changes = new ArrayList<>();
            changes.add("趋势权重 " + config.getTrendWeight() + " -> " + trendTarget);
            changes.add("稳定性权重 " + config.getStabilityWeight() + " -> " + stabilityTarget);
            changes.add("动量权重 " + config.getMomentumWeight() + " -> " + momentumTarget);
            changes.add("量价权重 " + config.getVolumeWeight() + " -> " + volumeTarget);
            QuantFactorConfigEntity proposed = copyConfig(config);
            proposed.setTrendWeight(trendTarget);
            proposed.setStabilityWeight(stabilityTarget);
            proposed.setMomentumWeight(momentumTarget);
            proposed.setVolumeWeight(volumeTarget);
            addSuggestion(result, "相对基准表现不足", "跑赢比例为" + result.getOutperformRatePct() + "% ，平均超额收益为" + result.getAverageExcessReturnPct() + "% 。",
                    changes, "提高持续趋势和稳定性要求，降低短期脉冲信号影响", proposed);
        }
        if (result.getSuccessCount() > 0 && result.getNoTradeCount() * 100 / result.getSuccessCount() >= 40) {
            int buyTarget = Math.max(config.getHoldScore() + 1, config.getBuyScore() - 2);
            int cooldownTarget = Math.max(0, config.getCooldownDays() - 1);
            List<String> changes = new ArrayList<>();
            changes.add("买入分数 " + config.getBuyScore() + " -> " + buyTarget);
            changes.add("卖出冷静期 " + config.getCooldownDays() + " -> " + cooldownTarget);
            QuantFactorConfigEntity proposed = copyConfig(config);
            proposed.setBuyScore(buyTarget);
            proposed.setCooldownDays(cooldownTarget);
            addSuggestion(result, "无交易标的过多", "无交易标的占比达到"
                            + result.getNoTradeCount() * 100 / result.getSuccessCount() + "% 。", changes,
                    "适度增加信号覆盖面；若同时存在大回撤，不应优先放宽入场条件", proposed);
        }
    }

    private void addSuggestion(BatchBacktestResultVO result, String issue, String reason,
                               List<String> adjustments, String expectedEffect, QuantFactorConfigEntity proposedConfig) {
        StrategyAdjustmentSuggestionVO suggestion = new StrategyAdjustmentSuggestionVO();
        suggestion.setIssue(issue); suggestion.setReason(reason);
        suggestion.setAdjustments(adjustments); suggestion.setExpectedEffect(expectedEffect);
        suggestion.setApplicable(proposedConfig != null);
        suggestion.setProposedConfig(proposedConfig);
        result.getAdjustmentSuggestions().add(suggestion);
    }

    private QuantFactorConfigEntity copyConfig(QuantFactorConfigEntity source) {
        return SmartBeanUtil.copy(source, QuantFactorConfigEntity.class);
    }

    private BacktestResultVO runBacktest(QuantSecurityEntity security, List<QuantDailyQuoteEntity> quotes,
                                         int startIndex, int endIndex, BacktestForm form) {
        return runBacktest(security, quotes, startIndex, endIndex, form, factorConfigService.getConfig());
    }

    private BacktestResultVO runBacktest(QuantSecurityEntity security, List<QuantDailyQuoteEntity> quotes,
                                         int startIndex, int endIndex, BacktestForm form,
                                         QuantFactorConfigEntity strategyConfig) {
        BacktestResultVO result = new BacktestResultVO();
        result.setSecurityId(security.getSecurityId());
        result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName());
        result.setStartDate(quotes.get(startIndex).getTradeDate());
        result.setEndDate(quotes.get(endIndex).getTradeDate());
        result.setInitialCapital(money(form.getInitialCapital()));
        result.setStrategyDescription("评分达到" + strategyConfig.getBuyScore() + "分买入，低于" + strategyConfig.getSellScore()
                + "分清仓，并执行ATR止损止盈、最大持有期和卖出冷静期；含佣金、印花税和滑点");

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
        int buyIndex = -1;
        int lastExitIndex = Integer.MIN_VALUE / 2;

        for (int i = startIndex; i <= endIndex; i++) {
            QuantDailyQuoteEntity today = quotes.get(i);
            QuantDecisionEngine.Metrics signal = decisionEngine.evaluate(quotes, i - 1, strategyConfig);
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
                } else if (signal.isSufficient() && signal.getScore() < strategyConfig.getSellScore()) {
                    rawSellPrice = open;
                    exitReason = "评分转弱";
                } else if (buyIndex >= 0 && i - buyIndex >= strategyConfig.getMaxHoldingDays()) {
                    rawSellPrice = open;
                    exitReason = "达到最大持有天数";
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
                    lastExitIndex = i;
                    buyIndex = -1;
                    exitedToday = true;
                }
            }
            if (!exitedToday && quantity.signum() == 0 && i - lastExitIndex > strategyConfig.getCooldownDays()
                    && signal.isSufficient() && signal.getScore() >= strategyConfig.getBuyScore() && open != null && open.signum() > 0) {
                buyPrice = open.multiply(BigDecimal.ONE.add(form.getSlippageRate()));
                BigDecimal unitCost = buyPrice.multiply(BigDecimal.ONE.add(form.getCommissionRate()));
                quantity = lotQuantity(cash, unitCost, security.getSecurityType());
                if (quantity.signum() > 0) {
                    BigDecimal amount = buyPrice.multiply(quantity);
                    BigDecimal fee = amount.multiply(form.getCommissionRate());
                    buyCost = amount.add(fee);
                    cash = cash.subtract(buyCost);
                    BigDecimal atr = signal.getAtr14() == null ? buyPrice.multiply(new BigDecimal("0.03")) : signal.getAtr14();
                    stopLoss = buyPrice.subtract(atr.multiply(strategyConfig.getAtrStopMultiplier())).max(buyPrice.multiply(new BigDecimal("0.85")));
                    targetPrice = buyPrice.add(atr.multiply(strategyConfig.getAtrTakeProfitMultiplier()));
                    openTrade = new BacktestTradeVO();
                    openTrade.setBuyDate(today.getTradeDate());
                    openTrade.setBuyPrice(price(buyPrice));
                    openTrade.setQuantity(quantity);
                    buyIndex = i;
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
        BigDecimal recommendedPositionPct = recommendedPositionPct(metrics.getScore(), setting);
        QuantFactorConfigEntity strategyConfig = factorConfigService.getConfig();
        String action = resolveAction(metrics.getScore(), held, positionPct, setting.getMaxSinglePositionPct(), strategyConfig);
        if ("ADD".equals(action) && positionPct.compareTo(recommendedPositionPct) >= 0) {
            action = "HOLD";
        }
        result.setAction(action);
        result.setActionLabel(actionLabel(action));
        result.setConfidence(resolveConfidence(metrics.getScore()));
        BigDecimal atr = metrics.getAtr14() == null ? currentPrice.multiply(new BigDecimal("0.03")) : metrics.getAtr14();
        result.setEntryLow(price(currentPrice.subtract(atr.multiply(new BigDecimal("0.50")))));
        result.setEntryHigh(price(currentPrice.add(atr.multiply(new BigDecimal("0.25")))));
        result.setStopLoss(price(currentPrice.subtract(atr.multiply(strategyConfig.getAtrStopMultiplier())).max(currentPrice.multiply(new BigDecimal("0.85")))));
        result.setTargetPrice1(price(currentPrice.add(atr.multiply(new BigDecimal("2")))));
        result.setTargetPrice2(price(currentPrice.add(atr.multiply(strategyConfig.getAtrTakeProfitMultiplier()))));
        result.setRecommendedPositionPct(recommendedPositionPct);
        populatePositionPlan(result, action, security, position, setting, currentPrice, recommendedPositionPct);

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
