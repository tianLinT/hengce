package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Getter;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyIndexClient;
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
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestHoldingVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestOrderVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistGroupDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistItemDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistGroupEntity;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistItemEntity;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class QuantPortfolioBacktestService {

    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantWatchlistGroupDao watchlistGroupDao;
    @Resource private QuantWatchlistItemDao watchlistItemDao;
    @Resource private QuantStrategyVersionService strategyVersionService;
    @Resource private EastmoneyIndexClient indexClient;
    @Resource private QuantPortfolioBacktestRunDao runDao;
    @Resource private QuantPortfolioBacktestOrderDao orderDao;
    @Resource private QuantPortfolioBacktestSnapshotDao snapshotDao;
    @Resource private QuantPortfolioBacktestHoldingDao holdingDao;

    private final QuantPortfolioBacktestEngine engine = new QuantPortfolioBacktestEngine();

    @Transactional(rollbackFor = Exception.class)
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
            persist(prepared.employeeId, form, result);
            return ResponseDTO.ok(result);
        } catch (IllegalArgumentException | BusinessException ex) {
            return ResponseDTO.userErrorParam(ex.getMessage());
        }
    }

    PreparedBacktest prepare(PortfolioBacktestForm form) {
        QuantFactorConfigEntity config = strategyVersionService.getConfig(form.getStrategyVersionId());
        if (config == null) throw new IllegalArgumentException("所选策略版本不存在");
        Long employeeId = currentEmployeeId();
        PoolContext pool = resolvePool(form, employeeId);
        if (pool.securities.isEmpty()) throw new IllegalArgumentException("股票池没有质量完整且日K充足的标的");
        List<QuantPortfolioBacktestEngine.SecurityData> data = loadSecurityData(pool.securities);
        if (data.isEmpty()) throw new IllegalArgumentException("股票池没有至少61根日K的可回测标的");
        LocalDate dataCutoffDate = data.stream().flatMap(item -> item.getQuotes().stream())
                .map(QuantDailyQuoteEntity::getTradeDate).max(LocalDate::compareTo).orElse(null);
        return new PreparedBacktest(employeeId, config, strategyVersionService.getVersionName(form.getStrategyVersionId()),
                pool.description, pool.securities.size(), dataCutoffDate, data, loadBenchmark(form.getBenchmarkCode()));
    }

    PortfolioBacktestResultVO executePrepared(PreparedBacktest prepared, PortfolioBacktestForm form,
                                               QuantFactorConfigEntity config) {
        PortfolioBacktestResultVO result = engine.run(prepared.data, config, form, prepared.benchmark);
        result.setPoolDescription(prepared.poolDescription); result.setSecurityCount(prepared.securityCount);
        result.setStrategyVersionName(prepared.strategyVersionName);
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
        result.setStrategyVersionName(run.getStrategyVersionName()); result.setInitialCapital(run.getInitialCapital());
        result.setFinalEquity(run.getFinalEquity()); result.setFinalCash(run.getFinalCash()); result.setTotalReturnPct(run.getTotalReturnPct());
        result.setAnnualizedReturnPct(run.getAnnualizedReturnPct()); result.setMaxDrawdownPct(run.getMaxDrawdownPct());
        result.setSharpeRatio(run.getSharpeRatio()); result.setCalmarRatio(run.getCalmarRatio()); result.setTurnoverRatePct(run.getTurnoverRatePct());
        result.setTotalFee(run.getTotalFee()); result.setTradeCount(run.getTradeCount()); result.setFailedOrderCount(run.getFailedOrderCount());
        result.setMaxObservedPositionCount(run.getMaxObservedPositionCount()); result.setBenchmarkCode(run.getBenchmarkCode());
        result.setBenchmarkName(benchmarkName(run.getBenchmarkCode())); result.setBenchmarkStatus(run.getBenchmarkStatus());
        result.setBenchmarkReturnPct(run.getBenchmarkReturnPct()); result.setExcessReturnPct(run.getExcessReturnPct());
        result.setBenchmarkNote(run.getBenchmarkNote()); result.setIndustryConcentrationStatus(run.getIndustryConcentrationStatus());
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
        for (QuantPortfolioBacktestHoldingEntity item : holdingDao.selectList(new LambdaQueryWrapper<QuantPortfolioBacktestHoldingEntity>()
                .eq(QuantPortfolioBacktestHoldingEntity::getRunId, runId).orderByAsc(QuantPortfolioBacktestHoldingEntity::getTradeDate)
                .orderByAsc(QuantPortfolioBacktestHoldingEntity::getSecurityId))) result.getHoldings().add(toHoldingVO(item));
        return ResponseDTO.ok(result);
    }

    private PoolContext resolvePool(PortfolioBacktestForm form, Long employeeId) {
        int limit = form.getLimit() == null ? 100 : form.getLimit();
        if (!"WATCHLIST".equals(form.getPoolType())) {
            String type = StringUtils.defaultIfBlank(form.getSecurityType(), "ALL");
            return new PoolContext(securityDao.selectBacktestSecurities(type, limit), marketPoolName(type));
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
        return new PoolContext(securities, "自选分组：" + group.getGroupName());
    }

    private List<QuantPortfolioBacktestEngine.SecurityData> loadSecurityData(List<QuantSecurityEntity> securities) {
        List<Long> ids = securities.stream().map(QuantSecurityEntity::getSecurityId).collect(Collectors.toList());
        Map<Long, List<QuantDailyQuoteEntity>> grouped = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .in(QuantDailyQuoteEntity::getSecurityId, ids).eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .orderByAsc(QuantDailyQuoteEntity::getSecurityId).orderByAsc(QuantDailyQuoteEntity::getTradeDate))
                .stream().collect(Collectors.groupingBy(QuantDailyQuoteEntity::getSecurityId));
        List<QuantPortfolioBacktestEngine.SecurityData> result = new ArrayList<>();
        for (QuantSecurityEntity security : securities) {
            List<QuantDailyQuoteEntity> quotes = grouped.get(security.getSecurityId());
            if (quotes != null && quotes.size() >= 61) result.add(new QuantPortfolioBacktestEngine.SecurityData(security, quotes));
        }
        return result;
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

    private void persist(Long employeeId, PortfolioBacktestForm form, PortfolioBacktestResultVO result) {
        QuantPortfolioBacktestRunEntity run = new QuantPortfolioBacktestRunEntity();
        run.setEmployeeId(employeeId); run.setStrategyVersionId(form.getStrategyVersionId());
        run.setStrategyVersionName(result.getStrategyVersionName()); run.setPoolType(form.getPoolType());
        run.setSecurityType(form.getSecurityType()); run.setWatchlistGroupId(form.getWatchlistGroupId());
        run.setPoolDescription(result.getPoolDescription()); run.setSecurityCount(result.getSecurityCount());
        run.setBenchmarkCode(result.getBenchmarkCode()); run.setBenchmarkStatus(result.getBenchmarkStatus());
        run.setStartDate(result.getStartDate()); run.setEndDate(result.getEndDate()); run.setInitialCapital(result.getInitialCapital());
        run.setFinalEquity(result.getFinalEquity()); run.setTotalReturnPct(result.getTotalReturnPct());
        run.setFinalCash(result.getFinalCash()); run.setAnnualizedReturnPct(result.getAnnualizedReturnPct());
        run.setMaxDrawdownPct(result.getMaxDrawdownPct()); run.setSharpeRatio(result.getSharpeRatio()); run.setCalmarRatio(result.getCalmarRatio());
        run.setTurnoverRatePct(result.getTurnoverRatePct()); run.setTotalFee(result.getTotalFee()); run.setTradeCount(result.getTradeCount());
        run.setFailedOrderCount(result.getFailedOrderCount()); run.setMaxObservedPositionCount(result.getMaxObservedPositionCount());
        run.setBenchmarkReturnPct(result.getBenchmarkReturnPct()); run.setExcessReturnPct(result.getExcessReturnPct());
        run.setBenchmarkNote(result.getBenchmarkNote()); run.setIndustryConcentrationStatus(result.getIndustryConcentrationStatus());
        run.setParametersJson(JSON.toJSONString(form)); run.setCreateTime(LocalDateTime.now());
        runDao.insert(run); result.setRunId(run.getRunId());

        for (PortfolioBacktestOrderVO item : result.getOrders()) {
            QuantPortfolioBacktestOrderEntity entity = new QuantPortfolioBacktestOrderEntity();
            entity.setRunId(run.getRunId()); entity.setSignalDate(item.getSignalDate()); entity.setTradeDate(item.getTradeDate());
            entity.setSecurityId(item.getSecurityId()); entity.setSymbol(item.getSymbol()); entity.setSecurityName(item.getSecurityName());
            entity.setSide(item.getSide()); entity.setOrderStatus(item.getStatus()); entity.setRequestedQuantity(item.getRequestedQuantity());
            entity.setFilledQuantity(item.getFilledQuantity()); entity.setFillPrice(item.getFillPrice()); entity.setAmount(item.getAmount());
            entity.setFee(item.getFee()); entity.setScore(item.getScore()); entity.setReason(item.getReason()); orderDao.insert(entity);
        }
        for (PortfolioBacktestPointVO item : result.getEquityCurve()) {
            QuantPortfolioBacktestSnapshotEntity entity = new QuantPortfolioBacktestSnapshotEntity();
            entity.setRunId(run.getRunId()); entity.setTradeDate(item.getTradeDate()); entity.setCash(item.getCash());
            entity.setMarketValue(item.getMarketValue()); entity.setTotalEquity(item.getTotalEquity()); entity.setPositionPct(item.getPositionPct());
            entity.setPositionCount(item.getPositionCount()); entity.setBenchmarkEquity(item.getBenchmarkEquity()); snapshotDao.insert(entity);
        }
        for (PortfolioBacktestHoldingVO item : result.getHoldings()) {
            QuantPortfolioBacktestHoldingEntity entity = new QuantPortfolioBacktestHoldingEntity();
            entity.setRunId(run.getRunId()); entity.setTradeDate(item.getTradeDate()); entity.setSecurityId(item.getSecurityId());
            entity.setSymbol(item.getSymbol()); entity.setSecurityName(item.getSecurityName()); entity.setQuantity(item.getQuantity());
            entity.setAverageCost(item.getAverageCost()); entity.setClosePrice(item.getClosePrice()); entity.setMarketValue(item.getMarketValue());
            entity.setUnrealizedProfit(item.getUnrealizedProfit()); entity.setPositionPct(item.getPositionPct()); holdingDao.insert(entity);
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
        private final List<QuantSecurityEntity> securities; private final String description;
        private PoolContext(List<QuantSecurityEntity> securities, String description) { this.securities = securities; this.description = description; }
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

        private PreparedBacktest(Long employeeId, QuantFactorConfigEntity config, String strategyVersionName,
                                 String poolDescription, Integer securityCount, LocalDate dataCutoffDate,
                                 List<QuantPortfolioBacktestEngine.SecurityData> data, Map<LocalDate, BigDecimal> benchmark) {
            this.employeeId = employeeId; this.config = config; this.strategyVersionName = strategyVersionName;
            this.poolDescription = poolDescription; this.securityCount = securityCount; this.dataCutoffDate = dataCutoffDate;
            this.data = data; this.benchmark = benchmark;
        }
    }
}
