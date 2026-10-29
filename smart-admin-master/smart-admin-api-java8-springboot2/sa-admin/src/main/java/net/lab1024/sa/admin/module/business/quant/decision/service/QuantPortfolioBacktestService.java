package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Getter;
import net.lab1024.sa.admin.module.business.quant.analysis.client.QuantIndexClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendPointVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendVO;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestHoldingDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestOrderDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestHoldingEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestOrderEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.RollingBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.OrderReasonStatVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestHoldingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestOrderVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantCorporateActionDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantCorporateActionEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityStatusHistoryService;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistGroupDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistItemDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistGroupEntity;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistItemEntity;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
public class QuantPortfolioBacktestService {

    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantWatchlistGroupDao watchlistGroupDao;
    @Resource private QuantWatchlistItemDao watchlistItemDao;
    @Resource private QuantStrategyVersionService strategyVersionService;
    @Resource private QuantIndexClient indexClient;
    @Resource private QuantPortfolioBacktestRunDao runDao;
    @Resource private QuantPortfolioBacktestOrderDao orderDao;
    @Resource private QuantPortfolioBacktestSnapshotDao snapshotDao;
    @Resource private QuantPortfolioBacktestHoldingDao holdingDao;
    @Resource private QuantPortfolioBacktestPersistenceService persistenceService;
    @Resource private QuantDataQualityService dataQualityService;
    @Resource private QuantCorporateActionDao corporateActionDao;
    @Resource private QuantCorporateActionBacktestService corporateActionBacktestService;
    @Resource private QuantDecisionEngine decisionEngine;
    @Resource private QuantSecurityStatusHistoryService securityStatusHistoryService;

    private QuantPortfolioBacktestEngine engine() { return new QuantPortfolioBacktestEngine(decisionEngine); }

    public ResponseDTO<PortfolioBacktestResultVO> run(PortfolioBacktestForm form) {
        if (form.getStartDate() != null && form.getEndDate() != null && form.getStartDate().isAfter(form.getEndDate())) {
            return ResponseDTO.userErrorParam("开始日期不能晚于结束日期");
        }
        if (form.getMaxSinglePositionPct().compareTo(form.getMaxTotalPositionPct()) > 0) {
            return ResponseDTO.userErrorParam("单只仓位上限不能大于总仓位上限");
        }
        try {
            PreparedBacktest prepared = prepare(form);
            PortfolioBacktestResultVO result = executePrepared(prepared, form, prepared.config);
            persistenceService.persist(prepared.employeeId, form, prepared.config, result);
            return ResponseDTO.ok(result);
        } catch (IllegalArgumentException | BusinessException ex) {
            return ResponseDTO.userErrorParam(ex.getMessage());
        }
    }

    PreparedBacktest prepare(PortfolioBacktestForm form) {
        QuantFactorConfigEntity config = strategyVersionService.getConfig(form.getStrategyVersionId());
        if (config == null) throw new IllegalArgumentException("所选策略版本不存在");
        Long employeeId = currentEmployeeId();
        String adjustType = normalizeAdjustType(form.getAdjustType());
        form.setAdjustType(adjustType);
        PoolContext pool = resolvePool(form, employeeId);
        if (pool.securities.isEmpty()) throw new IllegalArgumentException("股票池没有质量完整且日K充足的标的");
        List<QuantPortfolioBacktestEngine.SecurityData> data = loadSecurityData(pool.securities, adjustType);
        if (data.isEmpty()) throw new IllegalArgumentException("股票池没有至少61根日K的可回测标的");
        if (pool.historicalUniverse) attachHistoricalEligibility(data, form.getStartDate(), form.getEndDate());
        LocalDate dataCutoffDate = data.stream().flatMap(item -> item.getQuotes().stream())
                .map(QuantDailyQuoteEntity::getTradeDate).max(LocalDate::compareTo).orElse(null);
        return new PreparedBacktest(employeeId, config, strategyVersionService.getVersionName(form.getStrategyVersionId()),
                pool.description, pool.securities.size(), dataCutoffDate, data, loadBenchmark(form.getBenchmarkCode()),
                pool.historicalUniverse,
                loadCorporateActions(data, form.getStartDate(), form.getEndDate(), adjustType));
    }

    PortfolioBacktestResultVO executePrepared(PreparedBacktest prepared, PortfolioBacktestForm form,
                                               QuantFactorConfigEntity config) {
        PortfolioBacktestResultVO result = engine().run(prepared.data, config, form, prepared.benchmark, prepared.corporateActions);
        result.setDataCutoffDate(prepared.dataCutoffDate);
        result.setPoolDescription(prepared.poolDescription); result.setSecurityCount(prepared.securityCount);
        result.setStrategyVersionId(form.getStrategyVersionId());
        result.setStrategyVersionName(prepared.strategyVersionName);
        result.setFactorConfigFingerprint(QuantFactorConfigFingerprint.of(config));
        result.setBenchmarkCode(form.getBenchmarkCode()); result.setBenchmarkName(benchmarkName(form.getBenchmarkCode()));
        return result;
    }

    public ResponseDTO<List<QuantPortfolioBacktestRunEntity>> history(int limit) {
        int actual = Math.max(1, Math.min(limit, 50));
        return ResponseDTO.ok(runDao.selectList(new LambdaQueryWrapper<QuantPortfolioBacktestRunEntity>()
                .eq(QuantPortfolioBacktestRunEntity::getEmployeeId, currentEmployeeId())
                .orderByDesc(QuantPortfolioBacktestRunEntity::getRunId).last("LIMIT " + actual)));
    }

    public ResponseDTO<PortfolioBacktestResultVO> detail(Long runId) {
        QuantPortfolioBacktestRunEntity run = runDao.selectOne(new LambdaQueryWrapper<QuantPortfolioBacktestRunEntity>()
                .eq(QuantPortfolioBacktestRunEntity::getRunId, runId)
                .eq(QuantPortfolioBacktestRunEntity::getEmployeeId, currentEmployeeId()).last("LIMIT 1"));
        if (run == null) return ResponseDTO.userErrorParam("组合回测记录不存在");
        PortfolioBacktestResultVO result = new PortfolioBacktestResultVO();
        result.setRunId(run.getRunId()); result.setStartDate(run.getStartDate()); result.setEndDate(run.getEndDate());
        result.setPoolDescription(run.getPoolDescription()); result.setSecurityCount(run.getSecurityCount());
        result.setStrategyVersionId(run.getStrategyVersionId());
        result.setStrategyVersionName(run.getStrategyVersionName()); result.setInitialCapital(run.getInitialCapital());
        result.setFinalEquity(run.getFinalEquity()); result.setFinalCash(run.getFinalCash()); result.setTotalReturnPct(run.getTotalReturnPct());
        result.setAnnualizedReturnPct(run.getAnnualizedReturnPct()); result.setMaxDrawdownPct(run.getMaxDrawdownPct());
        result.setSharpeRatio(run.getSharpeRatio()); result.setSortinoRatio(run.getSortinoRatio()); result.setCalmarRatio(run.getCalmarRatio());
        result.setTurnoverRatePct(run.getTurnoverRatePct()); result.setTotalFee(run.getTotalFee()); result.setFeeRatioPct(run.getFeeRatioPct());
        result.setProfitFactor(run.getProfitFactor()); result.setTradeCount(run.getTradeCount()); result.setFailedOrderCount(run.getFailedOrderCount());
        result.setMaxObservedPositionCount(run.getMaxObservedPositionCount()); result.setAdjustType(run.getAdjustType());
        result.setCorporateActionCount(run.getCorporateActionCount()); result.setCorporateActionCashAmount(run.getCorporateActionCashAmount());
        result.setCorporateActionShareDelta(run.getCorporateActionShareDelta()); result.setCorporateActionNote(run.getCorporateActionNote());
        result.setBenchmarkCode(run.getBenchmarkCode());
        result.setBenchmarkName(benchmarkName(run.getBenchmarkCode())); result.setBenchmarkStatus(run.getBenchmarkStatus());
        result.setBenchmarkReturnPct(run.getBenchmarkReturnPct()); result.setExcessReturnPct(run.getExcessReturnPct());
        result.setBenchmarkNote(run.getBenchmarkNote()); result.setIndustryConcentrationStatus(run.getIndustryConcentrationStatus());
        result.setExecutionAuditNote(run.getExecutionAuditNote());
        restoreFactorConfigFingerprint(run.getParametersJson(), result);
        for (QuantPortfolioBacktestSnapshotEntity item : snapshotDao.selectList(new LambdaQueryWrapper<QuantPortfolioBacktestSnapshotEntity>()
                .eq(QuantPortfolioBacktestSnapshotEntity::getRunId, runId).orderByAsc(QuantPortfolioBacktestSnapshotEntity::getTradeDate))) {
            PortfolioBacktestPointVO point = new PortfolioBacktestPointVO();
            point.setTradeDate(item.getTradeDate()); point.setCash(item.getCash()); point.setMarketValue(item.getMarketValue());
            point.setTotalEquity(item.getTotalEquity()); point.setPositionPct(item.getPositionPct());
            point.setPositionCount(item.getPositionCount()); point.setBenchmarkEquity(item.getBenchmarkEquity()); result.getEquityCurve().add(point);
        }
        for (QuantPortfolioBacktestOrderEntity item : orderDao.selectList(new LambdaQueryWrapper<QuantPortfolioBacktestOrderEntity>()
                .eq(QuantPortfolioBacktestOrderEntity::getRunId, runId).orderByAsc(QuantPortfolioBacktestOrderEntity::getTradeDate)
                .orderByAsc(QuantPortfolioBacktestOrderEntity::getOrderId))) result.getOrders().add(toOrderVO(item));
        populateOrderExplainStats(result);
        for (QuantPortfolioBacktestHoldingEntity item : holdingDao.selectList(new LambdaQueryWrapper<QuantPortfolioBacktestHoldingEntity>()
                .eq(QuantPortfolioBacktestHoldingEntity::getRunId, runId).orderByAsc(QuantPortfolioBacktestHoldingEntity::getTradeDate)
                .orderByAsc(QuantPortfolioBacktestHoldingEntity::getSecurityId))) result.getHoldings().add(toHoldingVO(item));
        return ResponseDTO.ok(result);
    }

    private void restoreFactorConfigFingerprint(String parametersJson, PortfolioBacktestResultVO result) {
        if (StringUtils.isBlank(parametersJson)) return;
        try {
            JSONObject parameters = JSON.parseObject(parametersJson);
            result.setDataCutoffDate(parameters.getObject("dataCutoffDate", LocalDate.class));
            String fingerprint = parameters.getString("factorConfigFingerprint");
            if (StringUtils.isBlank(fingerprint)) {
                QuantFactorConfigEntity config = parameters.getObject("strategyConfig", QuantFactorConfigEntity.class);
                if (config != null) fingerprint = QuantFactorConfigFingerprint.of(config);
            }
            result.setFactorConfigFingerprint(fingerprint);
        } catch (RuntimeException ignored) {
            // 旧记录仅保存表单，详情仍可正常查看。
        }
    }


    private void populateOrderExplainStats(PortfolioBacktestResultVO result) {
        result.setFailedOrderCount((int) result.getOrders().stream().filter(item -> "FAILED".equals(item.getStatus())).count());
        result.setPartialOrderCount((int) result.getOrders().stream().filter(item -> "PARTIAL_FILLED".equals(item.getStatus())).count());
        result.setCancelledOrderCount((int) result.getOrders().stream().filter(item -> "CANCELLED".equals(item.getStatus())).count());
        result.setFailedOrderStats(orderReasonStats(result.getOrders(), "FAILED"));
        result.setPartialOrderStats(orderReasonStats(result.getOrders(), "PARTIAL_FILLED"));
    }

    private List<OrderReasonStatVO> orderReasonStats(List<PortfolioBacktestOrderVO> orders, String status) {
        Map<String, Integer> grouped = new HashMap<>();
        for (PortfolioBacktestOrderVO order : orders) {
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
    private PoolContext resolvePool(PortfolioBacktestForm form, Long employeeId) {
        int limit = form.getLimit() == null ? 100 : form.getLimit();
        if (!"WATCHLIST".equals(form.getPoolType())) {
            String type = StringUtils.defaultIfBlank(form.getSecurityType(), "ALL");
            if (form instanceof RollingBacktestForm && form.getStartDate() != null && form.getEndDate() != null) {
                List<QuantSecurityEntity> historical = securityDao.selectHistoricalValidationUniverse(
                        type, form.getStartDate().minusDays(180), form.getEndDate(), form.getAdjustType());
                if (historical == null) historical = Collections.emptyList();
                if (historical.size() > limit) historical = new ArrayList<>(historical.subList(0, limit));
                return new PoolContext(historical, "历史日期恢复的" + marketPoolName(type), true);
            }
            return new PoolContext(securityDao.selectBacktestSecurities(type, limit), marketPoolName(type), false);
        }
        if (form.getWatchlistGroupId() == null) throw new BusinessException("请选择自选分组");
        QuantWatchlistGroupEntity group = watchlistGroupDao.selectOne(new LambdaQueryWrapper<QuantWatchlistGroupEntity>()
                .eq(QuantWatchlistGroupEntity::getGroupId, form.getWatchlistGroupId())
                .eq(QuantWatchlistGroupEntity::getEmployeeId, employeeId)
                .eq(QuantWatchlistGroupEntity::getDeletedFlag, false).last("LIMIT 1"));
        if (group == null) throw new BusinessException("自选分组不存在或无权访问");
        List<Long> ids = watchlistItemDao.selectList(new LambdaQueryWrapper<QuantWatchlistItemEntity>()
                .eq(QuantWatchlistItemEntity::getGroupId, group.getGroupId()).orderByAsc(QuantWatchlistItemEntity::getSort)
                .orderByAsc(QuantWatchlistItemEntity::getItemId)).stream().map(QuantWatchlistItemEntity::getSecurityId).collect(Collectors.toList());
        List<QuantSecurityEntity> securities = ids.isEmpty() ? Collections.emptyList() : securityDao.selectBacktestSecuritiesByIds(ids, limit);
        return new PoolContext(securities, "自选分组：" + group.getGroupName(), false);
    }

    private void attachHistoricalEligibility(List<QuantPortfolioBacktestEngine.SecurityData> data,
                                             LocalDate startDate, LocalDate endDate) {
        List<Long> ids = data.stream().map(item -> item.getSecurity().getSecurityId()).collect(Collectors.toList());
        Map<Long, List<QuantSecurityStatusHistoryEntity>> histories = securityStatusHistoryService.load(
                ids, startDate == null ? null : startDate.minusDays(180), endDate);
        TreeSet<LocalDate> tradingDates = new TreeSet<>();
        for (QuantPortfolioBacktestEngine.SecurityData item : data) {
            for (QuantDailyQuoteEntity quote : item.getQuotes()) {
                if (quote.getTradeDate() != null
                        && (startDate == null || !quote.getTradeDate().isBefore(startDate))
                        && (endDate == null || !quote.getTradeDate().isAfter(endDate))) {
                    tradingDates.add(quote.getTradeDate());
                }
            }
        }
        for (QuantPortfolioBacktestEngine.SecurityData item : data) {
            List<QuantSecurityStatusHistoryEntity> securityHistories = histories.get(item.getSecurity().getSecurityId());
            for (LocalDate tradingDate : tradingDates) {
                QuantSecurityStatusHistoryService.Evaluation status = securityStatusHistoryService.evaluateStatus(
                        item.getSecurity(), tradingDate, securityHistories);
                if (!status.isEligible()
                        && (!"NOT_LISTED".equals(status.getCode()) || status.isHistoryCovered())) {
                    item.getEligibilityCodes().put(tradingDate, status.getCode());
                }
            }
            for (QuantDailyQuoteEntity quote : item.getQuotes()) {
                QuantSecurityStatusHistoryService.Evaluation evaluation = securityStatusHistoryService.evaluate(
                        item.getSecurity(), quote, securityHistories);
                if (!evaluation.isEligible()) item.getEligibilityCodes().put(quote.getTradeDate(), evaluation.getCode());
            }
        }
    }

    private List<QuantPortfolioBacktestEngine.SecurityData> loadSecurityData(List<QuantSecurityEntity> securities, String adjustType) {
        List<Long> ids = securities.stream().map(QuantSecurityEntity::getSecurityId).collect(Collectors.toList());
        Map<Long, List<QuantDailyQuoteEntity>> grouped = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .in(QuantDailyQuoteEntity::getSecurityId, ids).eq(QuantDailyQuoteEntity::getAdjustType, normalizeAdjustType(adjustType))
                .le(QuantDailyQuoteEntity::getTradeDate, dataQualityService.completedDailyKCutoffDate())
                .orderByAsc(QuantDailyQuoteEntity::getSecurityId).orderByAsc(QuantDailyQuoteEntity::getTradeDate))
                .stream().collect(Collectors.groupingBy(QuantDailyQuoteEntity::getSecurityId));
        List<QuantPortfolioBacktestEngine.SecurityData> result = new ArrayList<>();
        for (QuantSecurityEntity security : securities) {
            List<QuantDailyQuoteEntity> quotes = grouped.get(security.getSecurityId());
            if (quotes != null && quotes.size() >= 61) result.add(new QuantPortfolioBacktestEngine.SecurityData(security, quotes));
        }
        return result;
    }

    private Map<Long, List<QuantCorporateActionEntity>> loadCorporateActions(List<QuantPortfolioBacktestEngine.SecurityData> data,
                                                                              LocalDate startDate, LocalDate endDate,
                                                                              String adjustType) {
        if (!corporateActionBacktestService.enabledForAdjustType(adjustType) || data == null || data.isEmpty()) return Collections.emptyMap();
        LocalDate actualStart = startDate == null ? data.stream().flatMap(item -> item.getQuotes().stream())
                .map(QuantDailyQuoteEntity::getTradeDate).min(LocalDate::compareTo).orElse(null) : startDate;
        LocalDate actualEnd = endDate == null ? data.stream().flatMap(item -> item.getQuotes().stream())
                .map(QuantDailyQuoteEntity::getTradeDate).max(LocalDate::compareTo).orElse(null) : endDate;
        if (actualStart == null || actualEnd == null) return Collections.emptyMap();
        List<Long> ids = data.stream().map(item -> item.getSecurity().getSecurityId()).collect(Collectors.toList());
        return corporateActionDao.selectBySecurityIdsAndExDateRange(ids, actualStart, actualEnd)
                .stream().collect(Collectors.groupingBy(QuantCorporateActionEntity::getSecurityId));
    }

    private String normalizeAdjustType(String adjustType) {
        if ("forward_additive".equalsIgnoreCase(adjustType) || "none".equalsIgnoreCase(adjustType)) return adjustType.toLowerCase();
        return "forward";
    }

    private Map<LocalDate, BigDecimal> loadBenchmark(String code) {
        try {
            IndexTrendVO trend = indexClient.getIndexDailyHistory(code, 1600);
            Map<LocalDate, BigDecimal> result = new HashMap<>();
            for (IndexTrendPointVO point : trend.getPoints()) {
                if (point.getTime() != null && point.getTime().length() >= 10 && point.getClosePrice() != null) {
                    result.put(LocalDate.parse(point.getTime().substring(0, 10)), point.getClosePrice());
                }
            }
            return result;
        } catch (RuntimeException ignored) {
            return Collections.emptyMap();
        }
    }

    private PortfolioBacktestOrderVO toOrderVO(QuantPortfolioBacktestOrderEntity item) {
        PortfolioBacktestOrderVO vo = new PortfolioBacktestOrderVO();
        vo.setSignalDate(item.getSignalDate()); vo.setTradeDate(item.getTradeDate()); vo.setSecurityId(item.getSecurityId());
        vo.setSymbol(item.getSymbol()); vo.setSecurityName(item.getSecurityName()); vo.setSide(item.getSide()); vo.setStatus(item.getOrderStatus());
        vo.setRequestedQuantity(item.getRequestedQuantity()); vo.setFilledQuantity(item.getFilledQuantity()); vo.setFillPrice(item.getFillPrice());
        vo.setAmount(item.getAmount()); vo.setFee(item.getFee()); vo.setScore(item.getScore()); vo.setReason(item.getReason()); return vo;
    }

    private PortfolioBacktestHoldingVO toHoldingVO(QuantPortfolioBacktestHoldingEntity item) {
        PortfolioBacktestHoldingVO vo = new PortfolioBacktestHoldingVO();
        vo.setTradeDate(item.getTradeDate()); vo.setSecurityId(item.getSecurityId()); vo.setSymbol(item.getSymbol());
        vo.setSecurityName(item.getSecurityName()); vo.setQuantity(item.getQuantity()); vo.setAverageCost(item.getAverageCost());
        vo.setClosePrice(item.getClosePrice()); vo.setMarketValue(item.getMarketValue()); vo.setUnrealizedProfit(item.getUnrealizedProfit());
        vo.setPositionPct(item.getPositionPct()); return vo;
    }

    private String marketPoolName(String type) {
        if ("STOCK".equals(type)) return "质量完整的A股";
        if ("ETF".equals(type)) return "质量完整的ETF";
        return "质量完整的A股及ETF";
    }
    private String benchmarkName(String code) { return "000905.SH".equals(code) ? "中证500" : "沪深300"; }
    private Long currentEmployeeId() {
        Long id = AdminRequestUtil.getRequestUserId(); if (id == null) throw new BusinessException("无法获取当前登录用户"); return id;
    }

    private static class PoolContext {
        private final List<QuantSecurityEntity> securities; private final String description; private final boolean historicalUniverse;
        private PoolContext(List<QuantSecurityEntity> securities, String description, boolean historicalUniverse) {
            this.securities = securities; this.description = description; this.historicalUniverse = historicalUniverse;
        }
    }

    @Getter
    static class PreparedBacktest {
        private final Long employeeId;
        private final QuantFactorConfigEntity config;
        private final String strategyVersionName;
        private final String poolDescription;
        private final Integer securityCount;
        private final LocalDate dataCutoffDate;
        private final List<QuantPortfolioBacktestEngine.SecurityData> data;
        private final Map<LocalDate, BigDecimal> benchmark;
        private final boolean historicalUniverse;
        private final Map<Long, List<QuantCorporateActionEntity>> corporateActions;

        private PreparedBacktest(Long employeeId, QuantFactorConfigEntity config, String strategyVersionName,
                                 String poolDescription, Integer securityCount, LocalDate dataCutoffDate,
                                 List<QuantPortfolioBacktestEngine.SecurityData> data, Map<LocalDate, BigDecimal> benchmark,
                                 boolean historicalUniverse,
                                 Map<Long, List<QuantCorporateActionEntity>> corporateActions) {
            this.employeeId = employeeId; this.config = config; this.strategyVersionName = strategyVersionName;
            this.poolDescription = poolDescription; this.securityCount = securityCount; this.dataCutoffDate = dataCutoffDate;
            this.data = data; this.benchmark = benchmark; this.historicalUniverse = historicalUniverse;
            this.corporateActions = corporateActions;
        }
    }
}


