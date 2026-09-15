package net.lab1024.sa.admin.module.business.quant.intraday.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPaperAccountDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperAccountEntity;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantDecisionEngine;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantFactorConfigService;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayReplayDecisionDao;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayReplayRunDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantAdjustFactorSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayDecisionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayRunEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayReplayBatchForm;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayReplayForm;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayFeatureVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayBatchVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayDetailVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayStatsVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayReplayVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** 使用PIT分钟K前缀逐根计算的单日回放，不读取当前时点之后的数据。 */
@Service
public class QuantIntradayReplayService {

    private static final int MAX_DETAIL_ROWS = 2000;

    @Resource private QuantMinuteBarService quantMinuteBarService;
    @Resource private QuantIntradayFeatureEngine quantIntradayFeatureEngine;
    @Resource private QuantIntradayDecisionEngine quantIntradayDecisionEngine;
    @Resource private QuantIntradayStrategyConfigService quantIntradayStrategyConfigService;
    @Resource private QuantPriceBasisService quantPriceBasisService;
    @Resource private QuantIntradayReplayRunDao quantIntradayReplayRunDao;
    @Resource private QuantIntradayReplayDecisionDao quantIntradayReplayDecisionDao;
    @Resource private QuantDailyQuoteDao quantDailyQuoteDao;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDecisionEngine quantDecisionEngine;
    @Resource private QuantFactorConfigService quantFactorConfigService;
    @Resource private QuantMarketService quantMarketService;
    @Resource private QuantPaperAccountDao quantPaperAccountDao;

    public ResponseDTO<QuantIntradayReplayVO> run(QuantIntradayReplayForm form) {
        Long employeeId = currentEmployeeId();
        QuantSecurityEntity security = quantMarketService.getSecurity(form.getSecurityId());
        QuantIntradayReplayMetrics.FeeProfile feeProfile = resolveFeeProfile(employeeId, security);
        QuantIntradayStrategyConfigEntity config = quantIntradayStrategyConfigService.getByIdOrActive(form.getConfigId());
        QuantAdjustFactorSnapshotEntity basis = quantPriceBasisService.find(form.getSecurityId(), form.getTradeDate());
        if (basis == null) return ResponseDTO.userErrorParam("该交易日没有时点复权快照，禁止使用今天的数据重建历史回放");
        List<MinuteKlineVO> bars = quantMinuteBarService.list(form.getSecurityId(), form.getTradeDate(), config.getMainPeriod());
        if (bars.size() < 7) return ResponseDTO.userErrorParam("该交易日有效5分钟K不足7根，无法进行顺序回放");
        QuantSecurityEntity benchmark = resolveIntradayBenchmark(security);
        List<MinuteKlineVO> benchmarkBars = benchmark == null ? Collections.emptyList()
                : quantMinuteBarService.list(benchmark.getSecurityId(), form.getTradeDate(), config.getMainPeriod());
        List<MinuteKlineVO> oneMinuteBars = "1".equals(config.getMainPeriod()) ? bars
                : quantMinuteBarService.list(form.getSecurityId(), form.getTradeDate(), "1");

        List<QuantDailyQuoteEntity> history = quantDailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, form.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .lt(QuantDailyQuoteEntity::getTradeDate, form.getTradeDate())
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate).last("LIMIT 100"));
        Collections.reverse(history);
        if (history.size() < 60) return ResponseDTO.userErrorParam("回放日前历史日K不足60根，无法确定日线准入方向");
        QuantFactorConfigEntity dailyConfig = quantFactorConfigService.getConfig();
        QuantDecisionEngine.Metrics dailyMetrics = quantDecisionEngine.evaluate(history, history.size() - 1,
                dailyConfig, security.getSecurityType());
        String dailyAction = dailyMetrics.isSufficient() && dailyMetrics.getScore() >= dailyConfig.getBuyScore() ? "BUY" : "WAIT";
        BigDecimal previousClose = history.get(history.size() - 1).getClosePrice();
        BigDecimal atr = dailyMetrics.getAtr14() == null ? previousClose.multiply(new BigDecimal("0.03")) : dailyMetrics.getAtr14();
        BigDecimal adjustedStopLoss = previousClose.subtract(atr.multiply(dailyConfig.getAtrStopMultiplier()));
        BigDecimal stopLoss = quantPriceBasisService.toRaw(adjustedStopLoss, basis);

        QuantIntradayReplayRunEntity run = new QuantIntradayReplayRunEntity();
        run.setEmployeeId(employeeId); run.setSecurityId(form.getSecurityId()); run.setConfigId(config.getConfigId());
        run.setTraceId(traceId()); run.setPriceBasisSnapshotId(basis.getSnapshotId());
        run.setTradeDate(form.getTradeDate()); run.setRunStatus("RUNNING"); run.setBarCount(bars.size());
        run.setBuySignalCount(0); run.setReduceSignalCount(0); run.setExitSignalCount(0); run.setStartTime(LocalDateTime.now());
        quantIntradayReplayRunDao.insert(run);

        boolean held = false;
        boolean boughtToday = false;
        int entryIndex = -1;
        BigDecimal rawEntryPrice = null;
        int buyFillCount = 0;
        int sellFillCount = 0;
        for (int i = 5; i < bars.size(); i++) {
            List<MinuteKlineVO> prefix = new ArrayList<>(bars.subList(0, i + 1));
            List<MinuteKlineVO> benchmarkPrefix = benchmarkPrefix(benchmarkBars, end(bars.get(i)));
            QuantIntradayFeatureVO feature = quantIntradayFeatureEngine.evaluate(prefix, benchmarkPrefix,
                    benchmark == null ? null : benchmark.getSymbol(),
                    benchmark == null ? null : benchmark.getSecurityName(), config);
            QuantIntradayDecisionEngine.Input input = new QuantIntradayDecisionEngine.Input();
            input.setConfig(config); input.setFeature(feature); input.setDataValid(feature.isSufficient());
            input.setMarketStatus(session(bars.get(i))); input.setDailyAction(dailyAction); input.setHeld(held);
            input.setBuyAllowed("BUY".equals(dailyAction)); input.setCurrentPrice(bars.get(i).getClosePrice()); input.setStopLoss(stopLoss);
            QuantIntradayDecisionEngine.Evaluation evaluation = quantIntradayDecisionEngine.evaluate(input);
            String action = evaluation.getAction();
            MinuteKlineVO signalBar = bars.get(i);
            MinuteKlineVO fillBar = i + 1 < bars.size() ? bars.get(i + 1) : null;
            QuantIntradayReplayDecisionEntity decision = replayDecision(run, security, config, signalBar, fillBar,
                    action, evaluation.getReasons().isEmpty() ? null : evaluation.getReasons().get(0), boughtToday,
                    oneMinuteBars, feeProfile);
            updateSecondaryConfirmationCounts(run, decision);

            if (isBuy(action)) {
                run.setBuySignalCount(run.getBuySignalCount() + 1);
                if (!held && Boolean.TRUE.equals(decision.getExecutableFlag())) {
                    held = true; boughtToday = true;
                    run.setFirstBuyTime(decision.getFillTime()); run.setFirstBuyPrice(decision.getFillPrice());
                    entryIndex = firstBarAtOrAfter(bars, decision.getFillTime(), i + 1);
                    rawEntryPrice = replayRawFillPrice(config, decision, fillBar, oneMinuteBars);
                    buyFillCount++;
                }
            } else if ("REDUCE_POSITION".equals(action)) {
                run.setReduceSignalCount(run.getReduceSignalCount() + 1);
                if (held && Boolean.TRUE.equals(decision.getExecutableFlag())) sellFillCount++;
            } else if (isExit(action)) {
                run.setExitSignalCount(run.getExitSignalCount() + 1);
                // A股当日新买不可卖；风险信号会留痕，但不伪造成交。
            }
            quantIntradayReplayDecisionDao.insert(decision);
        }
        run.setClosePrice(bars.get(bars.size() - 1).getClosePrice());
        if (run.getFirstBuyPrice() != null && run.getFirstBuyPrice().signum() > 0) {
            run.setCloseReturnPct(run.getClosePrice().subtract(run.getFirstBuyPrice()).multiply(new BigDecimal("100"))
                    .divide(run.getFirstBuyPrice(), 4, RoundingMode.HALF_UP));
            QuantIntradayReplayMetrics.Result metrics = QuantIntradayReplayMetrics.calculate(
                    bars, entryIndex, rawEntryPrice, run.getFirstBuyPrice(), run.getClosePrice(), buyFillCount, sellFillCount,
                    feeProfile);
            run.setGrossReturnPct(metrics.getGrossReturnPct());
            run.setFeeCostPct(metrics.getFeeCostPct());
            run.setSlippageCostPct(metrics.getSlippageCostPct());
            run.setMaePct(metrics.getMaePct());
            run.setMfePct(metrics.getMfePct());
            run.setNetReturnPct(metrics.getNetReturnPct());
        }
        run.setRunStatus("SUCCESS"); run.setFinishTime(LocalDateTime.now());
        run.setMessage("使用交易日PIT复权快照；信号、委托、成交三阶时序分离；成交仅引用确认后可用K，滑点按分钟流动性分级；"
                + "回放统计同时记录毛/净收益、费用、滑点和MAE/MFE（" + feeProfile.getSource() + "）；1分钟确认"
                + (Boolean.TRUE.equals(config.getShadowModeFlag()) ? "仅作影子证据" : "正式门控新增买入并延后模拟成交" ) + "，"
                + "通过" + value(run.getSecondaryConfirmationCount()) + "、未通过" + value(run.getSecondaryConfirmationRejectedCount())
                + "、数据不足" + value(run.getSecondaryConfirmationUnavailableCount()) + "；A股当日买入不模拟卖出");
        quantIntradayReplayRunDao.updateById(run);
        return ResponseDTO.ok(toVO(run, security));
    }

    public ResponseDTO<QuantIntradayReplayBatchVO> batchRun(QuantIntradayReplayBatchForm form) {
        validateBatchForm(form);
        int maxRuns = Math.max(1, Math.min(80, form.getMaxRuns() == null ? 20 : form.getMaxRuns()));
        QuantIntradayReplayBatchVO result = new QuantIntradayReplayBatchVO();
        int requested = 0;
        int attempted = 0;
        int skipped = 0;
        LocalDate cursor = form.getStartDate();
        while (!cursor.isAfter(form.getEndDate())) {
            for (Long securityId : form.getSecurityIds()) {
                requested++;
                if (attempted >= maxRuns) {
                    skipped++;
                    continue;
                }
                if (securityId == null || isWeekend(cursor)) {
                    skipped++;
                    continue;
                }
                QuantIntradayReplayForm item = new QuantIntradayReplayForm();
                item.setSecurityId(securityId);
                item.setTradeDate(cursor);
                item.setConfigId(form.getConfigId());
                attempted++;
                ResponseDTO<QuantIntradayReplayVO> response = run(item);
                if (Boolean.TRUE.equals(response.getOk())) {
                    result.getSuccessList().add(response.getData());
                } else {
                    result.getFailureMessages().add(cursor + " / " + securityId + "：" + response.getMsg());
                }
            }
            cursor = cursor.plusDays(1);
        }
        result.setRequestedCount(requested);
        result.setSuccessCount(result.getSuccessList().size());
        result.setFailedCount(result.getFailureMessages().size());
        result.setSkippedCount(skipped);
        result.setStats(stats(200));
        return ResponseDTO.ok(result);
    }

    public QuantIntradayReplayStatsVO stats(int limit) {
        int safeLimit = Math.max(1, Math.min(500, limit));
        List<QuantIntradayReplayRunEntity> runs = quantIntradayReplayRunDao.selectList(new LambdaQueryWrapper<QuantIntradayReplayRunEntity>()
                .eq(QuantIntradayReplayRunEntity::getEmployeeId, currentEmployeeId())
                .orderByDesc(QuantIntradayReplayRunEntity::getRunId)
                .last("LIMIT " + safeLimit));
        Map<Long, QuantIntradayStrategyConfigEntity> configMap = new HashMap<>();
        for (QuantIntradayStrategyConfigEntity config : quantIntradayStrategyConfigService.list()) {
            configMap.put(config.getConfigId(), config);
        }
        Map<Long, ReplayAccumulator> byConfig = new LinkedHashMap<>();
        Map<String, ReplayAccumulator> byMarket = new LinkedHashMap<>();
        int successRuns = 0;
        for (QuantIntradayReplayRunEntity run : runs) {
            if (!"SUCCESS".equalsIgnoreCase(run.getRunStatus())) continue;
            successRuns++;
            String environment = marketEnvironment(run);
            ReplayAccumulator configAcc = byConfig.get(run.getConfigId());
            if (configAcc == null) {
                configAcc = new ReplayAccumulator();
                configAcc.configId = run.getConfigId();
                byConfig.put(run.getConfigId(), configAcc);
            }
            configAcc.add(run, environment);
            ReplayAccumulator marketAcc = byMarket.get(environment);
            if (marketAcc == null) {
                marketAcc = new ReplayAccumulator();
                marketAcc.environment = environment;
                byMarket.put(environment, marketAcc);
            }
            marketAcc.add(run, environment);
        }
        QuantIntradayReplayStatsVO result = new QuantIntradayReplayStatsVO();
        result.setTotalRuns(runs.size());
        result.setSuccessRuns(successRuns);
        result.setConfigCount(byConfig.size());
        for (ReplayAccumulator acc : byConfig.values()) {
            QuantIntradayReplayStatsVO.ConfigStat stat = acc.toConfigStat(configMap.get(acc.configId));
            result.getConfigStats().add(stat);
        }
        for (ReplayAccumulator acc : byMarket.values()) {
            result.getMarketStats().add(acc.toMarketStat());
        }
        result.setMessage("按最近" + safeLimit + "条回放记录统计；行情环境优先使用回放当日日K涨跌幅划分，上涨>=1.5%，下跌<=-1.5%，其余为震荡；"
                + "未成交样本不计入收益胜率，净收益已扣研究基线费用并保留MAE/MFE、费用和滑点汇总。样本越多越可信，单次统计只作参数筛选参考。");
        return result;
    }
    public List<QuantIntradayReplayRunEntity> history(int limit) {
        List<QuantIntradayReplayRunEntity> runs = quantIntradayReplayRunDao.selectList(new LambdaQueryWrapper<QuantIntradayReplayRunEntity>()
                .eq(QuantIntradayReplayRunEntity::getEmployeeId, currentEmployeeId())
                .orderByDesc(QuantIntradayReplayRunEntity::getRunId)
                .last("LIMIT " + Math.max(1, Math.min(100, limit))));
        List<Long> securityIds = runs.stream().map(QuantIntradayReplayRunEntity::getSecurityId)
                .filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        if (securityIds.isEmpty()) return runs;
        Map<Long, QuantSecurityEntity> securities = securityDao.selectBatchIds(securityIds).stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, item -> item, (left, right) -> left));
        for (QuantIntradayReplayRunEntity run : runs) {
            QuantSecurityEntity security = securities.get(run.getSecurityId());
            if (security == null) continue;
            run.setSymbol(security.getSymbol());
            run.setSecurityName(security.getSecurityName());
        }
        return runs;
    }

    /** 查询单次回放的逐次信号，并在当前数据版本上恢复1分钟影子确认状态。 */
    public QuantIntradayReplayDetailVO detail(Long runId) {
        return detail(runId, 0, MAX_DETAIL_ROWS);
    }

    /** 分页查询单次回放逐次信号，允许长批次继续向后审计。 */
    public QuantIntradayReplayDetailVO detail(Long runId, int offset, int limit) {
        if (runId == null) throw new BusinessException("回放编号不能为空");
        int safeOffset = sanitizeDetailOffset(offset);
        int safeLimit = sanitizeDetailLimit(limit);
        QuantIntradayReplayRunEntity run = quantIntradayReplayRunDao.selectOne(new LambdaQueryWrapper<QuantIntradayReplayRunEntity>()
                .eq(QuantIntradayReplayRunEntity::getRunId, runId)
                .eq(QuantIntradayReplayRunEntity::getEmployeeId, currentEmployeeId())
                .last("LIMIT 1"));
        if (run == null) throw new BusinessException("回放记录不存在或无权查看");
        LambdaQueryWrapper<QuantIntradayReplayDecisionEntity> decisionQuery =
                new LambdaQueryWrapper<QuantIntradayReplayDecisionEntity>()
                        .eq(QuantIntradayReplayDecisionEntity::getRunId, runId);
        int totalDecisionCount = quantIntradayReplayDecisionDao.selectCount(decisionQuery).intValue();
        List<QuantIntradayReplayDecisionEntity> decisions = quantIntradayReplayDecisionDao.selectList(
                decisionQuery.orderByAsc(QuantIntradayReplayDecisionEntity::getSignalTime)
                        .orderByAsc(QuantIntradayReplayDecisionEntity::getReplayDecisionId)
                        .last("LIMIT " + safeLimit + " OFFSET " + safeOffset));
        QuantIntradayStrategyConfigEntity config = quantIntradayStrategyConfigService.getByIdOrActive(run.getConfigId());
        List<MinuteKlineVO> oneMinuteBars = quantMinuteBarService.list(run.getSecurityId(), run.getTradeDate(), "1");
        int confirmed = 0, rejected = 0, insufficient = 0, unavailable = 0;
        int requiredBars = config == null || config.getConfirmBars() == null ? 2 : config.getConfirmBars();
        for (QuantIntradayReplayDecisionEntity decision : decisions) {
            QuantIntradaySecondaryConfirmationEngine.Result secondary = QuantIntradaySecondaryConfirmationEngine.evaluate(
                    oneMinuteBars, decision.getSignalTime(), lastBarEnd(oneMinuteBars),
                    decision.getAction(), requiredBars);
            decision.setSecondaryConfirmationStatus(secondary.getStatus());
            decision.setSecondaryConfirmationBars(secondary.getBarCount());
            decision.setSecondaryConfirmationNote(secondary.getNote());
            if ("CONFIRMED".equals(secondary.getStatus())) confirmed++;
            else if ("REJECTED".equals(secondary.getStatus())) rejected++;
            else if ("INSUFFICIENT".equals(secondary.getStatus()) || "GAPPED".equals(secondary.getStatus())) insufficient++;
            else if ("UNAVAILABLE".equals(secondary.getStatus())) unavailable++;
        }
        QuantSecurityEntity security = securityDao.selectById(run.getSecurityId());
        QuantIntradayReplayDetailVO result = new QuantIntradayReplayDetailVO();
        result.setSummary(toVO(run, security == null ? new QuantSecurityEntity() : security));
        result.setDecisions(decisions);
        result.setConfirmedCount(confirmed);
        result.setRejectedCount(rejected);
        result.setInsufficientCount(insufficient);
        result.setUnavailableCount(unavailable);
        applyDetailPaging(result, totalDecisionCount, safeOffset, safeLimit, decisions.size());
        boolean hasMore = Boolean.TRUE.equals(result.getHasMore());
        result.setMessage((hasMore
                ? "明细还有后续记录，可调整分页偏移继续查询；"
                : "逐次明细完整返回；")
                + "按回放绑定的交易日和策略版本查询；1分钟确认"
                + (config != null && !Boolean.TRUE.equals(config.getShadowModeFlag())
                ? "正式门控新增买入，减仓和退出不受阻断。" : "仍为影子证据，不改变正式信号。"));
        return result;
    }

    int sanitizeDetailOffset(int offset) {
        return Math.max(0, Math.min(100000, offset));
    }

    int sanitizeDetailLimit(int limit) {
        return Math.max(1, Math.min(MAX_DETAIL_ROWS, limit));
    }

    void applyDetailPaging(QuantIntradayReplayDetailVO result, int totalCount,
                           int offset, int limit, int returnedCount) {
        int safeTotal = Math.max(0, totalCount);
        int safeReturned = Math.max(0, returnedCount);
        boolean hasMore = safeReturned > 0 && offset + safeReturned < safeTotal;
        result.setTotalDecisionCount(safeTotal);
        result.setReturnedDecisionCount(safeReturned);
        result.setOffset(offset);
        result.setLimit(limit);
        result.setHasMore(hasMore);
        result.setNextOffset(hasMore ? offset + safeReturned : null);
        result.setTruncated(hasMore);
    }

    private void validateBatchForm(QuantIntradayReplayBatchForm form) {
        if (form.getSecurityIds() == null || form.getSecurityIds().isEmpty()) throw new BusinessException("批量回放至少选择一个标的");
        if (form.getStartDate() == null || form.getEndDate() == null) throw new BusinessException("批量回放日期不能为空");
        if (form.getEndDate().isBefore(form.getStartDate())) throw new BusinessException("结束日期不能早于开始日期");
        if (form.getStartDate().plusDays(120).isBefore(form.getEndDate())) throw new BusinessException("单次批量回放日期跨度不能超过120天");
    }

    private boolean isWeekend(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY;
    }

    private String marketEnvironment(QuantIntradayReplayRunEntity run) {
        QuantDailyQuoteEntity quote = quantDailyQuoteDao.selectOne(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, run.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .eq(QuantDailyQuoteEntity::getTradeDate, run.getTradeDate())
                .last("LIMIT 1"));
        BigDecimal pct = null;
        if (quote != null && quote.getPrevClose() != null && quote.getPrevClose().signum() > 0 && quote.getClosePrice() != null) {
            pct = quote.getClosePrice().subtract(quote.getPrevClose()).multiply(new BigDecimal("100"))
                    .divide(quote.getPrevClose(), 4, RoundingMode.HALF_UP);
        }
        if (pct == null) pct = run.getCloseReturnPct();
        if (pct == null) return "NO_FILL";
        if (pct.compareTo(new BigDecimal("1.5")) >= 0) return "UP";
        if (pct.compareTo(new BigDecimal("-1.5")) <= 0) return "DOWN";
        return "SIDEWAYS";
    }

    private String marketEnvironmentName(String environment) {
        if ("UP".equals(environment)) return "上涨日";
        if ("DOWN".equals(environment)) return "下跌日";
        if ("SIDEWAYS".equals(environment)) return "震荡日";
        return "未成交/无收益";
    }

    private static class ReplayAccumulator {
        private Long configId;
        private String environment;
        private int sampleCount;
        private int successCount;
        private int buySignalTotal;
        private int reduceSignalTotal;
        private int exitSignalTotal;
        private int winCount;
        private int returnCount;
        private int upMarketCount;
        private int sidewaysMarketCount;
        private int downMarketCount;
        private int noFillCount;
        private BigDecimal returnSum = BigDecimal.ZERO;
        private BigDecimal netReturnSum = BigDecimal.ZERO;
        private BigDecimal maeSum = BigDecimal.ZERO;
        private BigDecimal mfeSum = BigDecimal.ZERO;
        private BigDecimal feeSum = BigDecimal.ZERO;
        private BigDecimal slippageSum = BigDecimal.ZERO;
        private Map<LocalDate, BigDecimal> dailyNetSum = new TreeMap<>();
        private Map<LocalDate, Integer> dailyNetCount = new TreeMap<>();
        private BigDecimal bestReturnPct;
        private BigDecimal worstReturnPct;

        private void add(QuantIntradayReplayRunEntity run, String env) {
            sampleCount++;
            if ("SUCCESS".equalsIgnoreCase(run.getRunStatus())) successCount++;
            buySignalTotal += value(run.getBuySignalCount());
            reduceSignalTotal += value(run.getReduceSignalCount());
            exitSignalTotal += value(run.getExitSignalCount());
            if ("UP".equals(env)) upMarketCount++;
            else if ("DOWN".equals(env)) downMarketCount++;
            else if ("SIDEWAYS".equals(env)) sidewaysMarketCount++;
            else noFillCount++;
            BigDecimal ret = run.getCloseReturnPct();
            if (ret == null) {
                if (!"NO_FILL".equals(env)) noFillCount++;
                return;
            }
            returnCount++;
            returnSum = returnSum.add(ret);
            if (run.getNetReturnPct() != null) netReturnSum = netReturnSum.add(run.getNetReturnPct());
            if (run.getNetReturnPct() != null && run.getTradeDate() != null) {
                dailyNetSum.put(run.getTradeDate(), dailyNetSum.getOrDefault(run.getTradeDate(), BigDecimal.ZERO)
                        .add(run.getNetReturnPct()));
                dailyNetCount.put(run.getTradeDate(), dailyNetCount.getOrDefault(run.getTradeDate(), 0) + 1);
            }
            if (run.getMaePct() != null) maeSum = maeSum.add(run.getMaePct());
            if (run.getMfePct() != null) mfeSum = mfeSum.add(run.getMfePct());
            if (run.getFeeCostPct() != null) feeSum = feeSum.add(run.getFeeCostPct());
            if (run.getSlippageCostPct() != null) slippageSum = slippageSum.add(run.getSlippageCostPct());
            if (ret.signum() > 0) winCount++;
            if (bestReturnPct == null || ret.compareTo(bestReturnPct) > 0) bestReturnPct = ret;
            if (worstReturnPct == null || ret.compareTo(worstReturnPct) < 0) worstReturnPct = ret;
        }

        private QuantIntradayReplayStatsVO.ConfigStat toConfigStat(QuantIntradayStrategyConfigEntity config) {
            QuantIntradayReplayStatsVO.ConfigStat stat = new QuantIntradayReplayStatsVO.ConfigStat();
            stat.setConfigId(configId);
            if (config != null) {
                stat.setVersionNo(config.getVersionNo());
                stat.setVersionName(config.getVersionName());
                stat.setActiveFlag(config.getActiveFlag());
            }
            stat.setSampleCount(sampleCount);
            stat.setSuccessCount(successCount);
            stat.setBuySignalTotal(buySignalTotal);
            stat.setReduceSignalTotal(reduceSignalTotal);
            stat.setExitSignalTotal(exitSignalTotal);
            stat.setAvgReturnPct(avgReturn());
            stat.setAvgNetReturnPct(avg(netReturnSum));
            stat.setWinRatePct(winRate());
            stat.setBestReturnPct(bestReturnPct);
            stat.setWorstReturnPct(worstReturnPct);
            stat.setAvgMaePct(avg(maeSum));
            stat.setAvgMfePct(avg(mfeSum));
            stat.setTotalFeeCostPct(feeSum);
            stat.setTotalSlippageCostPct(slippageSum);
            List<BigDecimal> dailyReturns = new ArrayList<>();
            for (LocalDate date : dailyNetSum.keySet()) {
                Integer count = dailyNetCount.get(date);
                if (count != null && count > 0) {
                    dailyReturns.add(dailyNetSum.get(date).divide(new BigDecimal(count), 4, RoundingMode.HALF_UP));
                }
            }
            stat.setCrossDayCompoundedNetReturnPct(QuantIntradayReplayMetrics.compoundedReturnPct(dailyReturns));
            stat.setCrossDayMaxDrawdownPct(QuantIntradayReplayMetrics.maxDrawdownPct(dailyReturns));
            stat.setCrossDayCount(dailyReturns.size());
            stat.setUpMarketCount(upMarketCount);
            stat.setSidewaysMarketCount(sidewaysMarketCount);
            stat.setDownMarketCount(downMarketCount);
            stat.setNoFillCount(noFillCount);
            return stat;
        }

        private QuantIntradayReplayStatsVO.MarketStat toMarketStat() {
            QuantIntradayReplayStatsVO.MarketStat stat = new QuantIntradayReplayStatsVO.MarketStat();
            stat.setMarketEnvironment(environment);
            stat.setMarketEnvironmentName("UP".equals(environment) ? "上涨日" : "DOWN".equals(environment) ? "下跌日" : "SIDEWAYS".equals(environment) ? "震荡日" : "未成交/无收益");
            stat.setSampleCount(sampleCount);
            stat.setSuccessCount(successCount);
            stat.setAvgReturnPct(avgReturn());
            stat.setAvgNetReturnPct(avg(netReturnSum));
            stat.setWinRatePct(winRate());
            return stat;
        }

        private BigDecimal avgReturn() {
            return returnCount == 0 ? null : returnSum.divide(new BigDecimal(returnCount), 4, RoundingMode.HALF_UP);
        }

        private BigDecimal avg(BigDecimal sum) {
            return returnCount == 0 || sum == null ? null : sum.divide(new BigDecimal(returnCount), 4, RoundingMode.HALF_UP);
        }

        private BigDecimal winRate() {
            return returnCount == 0 ? null : new BigDecimal(winCount).multiply(new BigDecimal("100"))
                    .divide(new BigDecimal(returnCount), 2, RoundingMode.HALF_UP);
        }

        private int value(Integer value) { return value == null ? 0 : value; }
    }
    private QuantIntradayReplayDecisionEntity replayDecision(QuantIntradayReplayRunEntity run,
            QuantSecurityEntity security, QuantIntradayStrategyConfigEntity config, MinuteKlineVO signalBar,
            MinuteKlineVO fillBar, String action, String reason, boolean boughtToday,
            List<MinuteKlineVO> oneMinuteBars, QuantIntradayReplayMetrics.FeeProfile feeProfile) {
        QuantIntradayReplayDecisionEntity result = new QuantIntradayReplayDecisionEntity();
        LocalDateTime signalTime = end(signalBar);
        result.setRunId(run.getRunId()); result.setTraceId(traceId()); result.setSecurityId(security.getSecurityId());
        result.setSignalTime(signalTime); result.setSignalBarEnd(signalTime); result.setAction(action);
        result.setSignalPrice(signalBar.getClosePrice()); result.setReason(reason); result.setCreateTime(LocalDateTime.now());
        QuantIntradaySecondaryConfirmationEngine.Result secondary = QuantIntradaySecondaryConfirmationEngine.evaluate(
                oneMinuteBars, signalTime, lastBarEnd(oneMinuteBars), action,
                config.getConfirmBars() == null ? 2 : config.getConfirmBars());
        result.setSecondaryConfirmationStatus(secondary.getStatus());
        result.setSecondaryConfirmationBars(secondary.getBarCount());
        result.setSecondaryConfirmationNote(secondary.getNote());
        boolean secondaryGate = QuantIntradaySecondaryConfirmationEngine.requiresBuyGate(
                Boolean.TRUE.equals(config.getShadowModeFlag()), action);
        result.setReason(append(result.getReason(), "1分钟" + (secondaryGate ? "正式" : "影子")
                + "确认" + secondary.getStatus() + "：" + secondary.getNote()));
        if (!quantIntradayDecisionEngine.isTradeReference(action)) {
            result.setTradability("NOT_APPLICABLE"); result.setExecutableFlag(false); return result;
        }
        if (isExit(action) && boughtToday) {
            result.setTradability("T_PLUS_ONE_BLOCKED"); result.setExecutableFlag(false);
            result.setReason(append(reason, "A股当日新买不可卖，仅保留退出风险信号")); return result;
        }
        if (secondaryGate && !secondary.isConfirmed()) {
            result.setTradability("SECONDARY_CONFIRMATION_BLOCKED"); result.setExecutableFlag(false);
            result.setReason(append(result.getReason(), "新增买入未通过信号后的1分钟连续确认")); return result;
        }
        MinuteKlineVO effectiveFillBar = secondaryGate
                ? firstBarAfter(oneMinuteBars, secondary.getEvaluatedAt()) : fillBar;
        if (effectiveFillBar == null || start(effectiveFillBar, secondaryGate ? 1 : period(config)).isBefore(signalTime)) {
            result.setTradability("NO_NEXT_BAR"); result.setExecutableFlag(false);
            result.setReason(append(reason, "没有满足时序约束的下一根分钟K")); return result;
        }
        MinuteKlineVO liquidityLeft = secondaryGate ? previousBar(oneMinuteBars, effectiveFillBar) : signalBar;
        BigDecimal averageAmount = averageAmount(liquidityLeft == null ? effectiveFillBar : liquidityLeft, effectiveFillBar);
        BigDecimal minimum = config.getMinAvgMinuteAmount() == null ? BigDecimal.ZERO : config.getMinAvgMinuteAmount();
        if (averageAmount.compareTo(minimum) < 0) {
            result.setTradability("LOW_LIQUIDITY"); result.setExecutableFlag(false);
            result.setReason(append(reason, "分钟成交额低于回放流动性门槛")); return result;
        }
        LocalDateTime orderTime = secondaryGate ? secondary.getEvaluatedAt().plusSeconds(1) : signalTime.plusSeconds(1);
        LocalDateTime fillTime = secondaryGate ? end(effectiveFillBar) : orderTime;
        result.setOrderTime(orderTime); result.setFillTime(fillTime);
        result.setFillBarStart(start(effectiveFillBar, secondaryGate ? 1 : period(config)));
        result.setTradability("REPLAY_BAR_AVAILABLE"); result.setExecutableFlag(true);
        BigDecimal rawFillPrice = secondaryGate ? effectiveFillBar.getClosePrice() : effectiveFillBar.getOpenPrice();
        result.setFillPrice(slippedPrice(rawFillPrice, averageAmount, action, feeProfile));
        assertTimeline(result);
        return result;
    }

    private void assertTimeline(QuantIntradayReplayDecisionEntity value) {
        if (!value.getSignalTime().isBefore(value.getOrderTime()) || value.getOrderTime().isAfter(value.getFillTime())
                || value.getFillBarStart().isBefore(value.getSignalBarEnd())) {
            throw new BusinessException("回放时序不合法：必须满足 signalTime < orderTime <= fillTime 且 fillBarStart >= signalBarEnd");
        }
    }

    private BigDecimal slippedPrice(BigDecimal price, BigDecimal amount, String action,
                                    QuantIntradayReplayMetrics.FeeProfile feeProfile) {
        if (price == null) return null;
        BigDecimal configured = feeProfile == null ? null : feeProfile.slippageAmount(price, isBuy(action));
        if (configured != null) return configured;
        BigDecimal slip = amount.compareTo(new BigDecimal("5000000")) >= 0 ? new BigDecimal("0.01")
                : amount.compareTo(new BigDecimal("1000000")) >= 0 ? new BigDecimal("0.03") : new BigDecimal("0.05");
        return (isBuy(action) ? price.add(slip) : price.subtract(slip)).max(new BigDecimal("0.01"));
    }

    private BigDecimal averageAmount(MinuteKlineVO left, MinuteKlineVO right) {
        BigDecimal a = left.getAmount() == null ? BigDecimal.ZERO : left.getAmount();
        BigDecimal b = right.getAmount() == null ? BigDecimal.ZERO : right.getAmount();
        return a.add(b).divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
    }

    private List<MinuteKlineVO> benchmarkPrefix(List<MinuteKlineVO> benchmarkBars, LocalDateTime signalTime) {
        if (benchmarkBars == null || benchmarkBars.isEmpty() || signalTime == null) return Collections.emptyList();
        List<MinuteKlineVO> result = new ArrayList<>();
        for (MinuteKlineVO bar : benchmarkBars) {
            LocalDateTime end = end(bar);
            if (end != null && !end.isAfter(signalTime)) result.add(bar);
        }
        return result;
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
    private LocalDateTime end(MinuteKlineVO bar) { return bar == null ? null : bar.getBarEnd() == null ? bar.getTime() : bar.getBarEnd(); }
    private LocalDateTime start(MinuteKlineVO bar, int period) {
        if (bar.getBarStart() != null) return bar.getBarStart();
        return end(bar).minusMinutes(period);
    }
    private int period(QuantIntradayStrategyConfigEntity config) {
        try { return Math.max(1, Integer.parseInt(config.getMainPeriod())); } catch (Exception ignored) { return 5; }
    }
    private LocalDateTime lastBarEnd(List<MinuteKlineVO> bars) {
        if (bars == null) return null;
        return bars.stream().map(this::end).filter(item -> item != null).max(LocalDateTime::compareTo).orElse(null);
    }
    private MinuteKlineVO firstBarAfter(List<MinuteKlineVO> bars, LocalDateTime time) {
        if (bars == null || time == null) return null;
        return bars.stream().filter(item -> end(item) != null && end(item).isAfter(time))
                .filter(item -> item.getClosePrice() != null && item.getClosePrice().signum() > 0)
                .min(java.util.Comparator.comparing(this::end)).orElse(null);
    }
    private MinuteKlineVO previousBar(List<MinuteKlineVO> bars, MinuteKlineVO target) {
        LocalDateTime targetEnd = end(target);
        if (bars == null || targetEnd == null) return null;
        return bars.stream().filter(item -> end(item) != null && end(item).isBefore(targetEnd))
                .max(java.util.Comparator.comparing(this::end)).orElse(null);
    }
    private int firstBarAtOrAfter(List<MinuteKlineVO> bars, LocalDateTime time, int fallback) {
        if (bars == null || bars.isEmpty() || time == null) return Math.max(0, Math.min(fallback, bars == null ? 0 : bars.size() - 1));
        for (int index = Math.max(0, fallback); index < bars.size(); index++) {
            LocalDateTime barEnd = end(bars.get(index));
            if (barEnd != null && !barEnd.isBefore(time)) return index;
        }
        return bars.size() - 1;
    }
    private BigDecimal replayRawFillPrice(QuantIntradayStrategyConfigEntity config,
            QuantIntradayReplayDecisionEntity decision, MinuteKlineVO fiveMinuteFill,
            List<MinuteKlineVO> oneMinuteBars) {
        if (QuantIntradaySecondaryConfirmationEngine.requiresBuyGate(
                Boolean.TRUE.equals(config.getShadowModeFlag()), decision.getAction())) {
            MinuteKlineVO fill = firstBarAfter(oneMinuteBars,
                    decision.getSignalTime() == null ? null : confirmationTime(oneMinuteBars, decision));
            if (fill != null) return fill.getClosePrice();
        }
        return fiveMinuteFill == null ? null : fiveMinuteFill.getOpenPrice();
    }
    private LocalDateTime confirmationTime(List<MinuteKlineVO> bars, QuantIntradayReplayDecisionEntity decision) {
        QuantIntradaySecondaryConfirmationEngine.Result confirmation = QuantIntradaySecondaryConfirmationEngine.evaluate(
                bars, decision.getSignalTime(), lastBarEnd(bars), decision.getAction(),
                Math.max(1, value(decision.getSecondaryConfirmationBars())));
        return confirmation.getEvaluatedAt();
    }
    private String session(MinuteKlineVO bar) { return end(bar).toLocalTime().isAfter(java.time.LocalTime.of(11, 30)) ? "TRADING_PM" : "TRADING_AM"; }
    private String append(String left, String right) { return left == null ? right : left + "；" + right; }
    private boolean isBuy(String action) { return "BUY_PROBE".equals(action) || "ADD_POSITION".equals(action); }
    private boolean isExit(String action) { return "REDUCE_POSITION".equals(action) || "SELL_EXIT".equals(action) || "STOP_LOSS".equals(action); }
    private String traceId() { return UUID.randomUUID().toString().replace("-", ""); }

    private QuantIntradayReplayVO toVO(QuantIntradayReplayRunEntity run, QuantSecurityEntity security) {
        QuantIntradayReplayVO vo = new QuantIntradayReplayVO();
        vo.setRunId(run.getRunId()); vo.setTraceId(run.getTraceId()); vo.setPriceBasisSnapshotId(run.getPriceBasisSnapshotId());
        vo.setSecurityId(run.getSecurityId()); vo.setSymbol(security.getSymbol()); vo.setSecurityName(security.getSecurityName());
        vo.setTradeDate(run.getTradeDate()); vo.setBarCount(run.getBarCount()); vo.setBuySignalCount(run.getBuySignalCount());
        vo.setReduceSignalCount(run.getReduceSignalCount()); vo.setExitSignalCount(run.getExitSignalCount());
        vo.setFirstBuyTime(run.getFirstBuyTime()); vo.setFirstBuyPrice(run.getFirstBuyPrice()); vo.setClosePrice(run.getClosePrice());
        vo.setCloseReturnPct(run.getCloseReturnPct()); vo.setGrossReturnPct(run.getGrossReturnPct());
        vo.setFeeCostPct(run.getFeeCostPct()); vo.setSlippageCostPct(run.getSlippageCostPct());
        vo.setMaePct(run.getMaePct()); vo.setMfePct(run.getMfePct()); vo.setNetReturnPct(run.getNetReturnPct());
        vo.setSecondaryConfirmationCount(run.getSecondaryConfirmationCount());
        vo.setSecondaryConfirmationRejectedCount(run.getSecondaryConfirmationRejectedCount());
        vo.setSecondaryConfirmationUnavailableCount(run.getSecondaryConfirmationUnavailableCount());
        vo.setMessage(run.getMessage()); return vo;
    }

    private void updateSecondaryConfirmationCounts(QuantIntradayReplayRunEntity run,
                                                   QuantIntradayReplayDecisionEntity decision) {
        if (decision == null || "NOT_APPLICABLE".equals(decision.getSecondaryConfirmationStatus())) return;
        String status = decision.getSecondaryConfirmationStatus();
        if ("CONFIRMED".equals(status)) run.setSecondaryConfirmationCount(value(run.getSecondaryConfirmationCount()) + 1);
        else if ("REJECTED".equals(status)) run.setSecondaryConfirmationRejectedCount(value(run.getSecondaryConfirmationRejectedCount()) + 1);
        else run.setSecondaryConfirmationUnavailableCount(value(run.getSecondaryConfirmationUnavailableCount()) + 1);
    }

    private int value(Integer value) { return value == null ? 0 : value; }

    private QuantIntradayReplayMetrics.FeeProfile resolveFeeProfile(Long employeeId, QuantSecurityEntity security) {
        try {
            QuantPaperAccountEntity account = quantPaperAccountDao.selectOne(new LambdaQueryWrapper<QuantPaperAccountEntity>()
                    .eq(QuantPaperAccountEntity::getEmployeeId, employeeId)
                    .orderByDesc(QuantPaperAccountEntity::getAccountId).last("LIMIT 1"));
            if (account != null) {
                return QuantIntradayReplayMetrics.FeeProfile.fromAccount(account.getCommissionRate(),
                        account.getStampDutyRate(), account.getTransferFeeRate(), account.getMinimumCommission(),
                        account.getSlippageRate(), security != null && "STOCK".equalsIgnoreCase(security.getSecurityType()));
            }
        } catch (RuntimeException ignored) {
            // 账户表未升级或暂时不可用时，回放仍可使用明确的研究基线。
        }
        return QuantIntradayReplayMetrics.FeeProfile.baseline(security != null
                && "STOCK".equalsIgnoreCase(security.getSecurityType()));
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
