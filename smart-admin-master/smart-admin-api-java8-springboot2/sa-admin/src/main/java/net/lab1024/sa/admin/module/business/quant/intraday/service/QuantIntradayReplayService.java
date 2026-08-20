package net.lab1024.sa.admin.module.business.quant.intraday.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantDecisionEngine;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantFactorConfigService;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayReplayDecisionDao;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayReplayRunDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantAdjustFactorSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayDecisionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayRunEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayReplayForm;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayFeatureVO;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** 使用PIT分钟K前缀逐根计算的单日回放，不读取当前时点之后的数据。 */
@Service
public class QuantIntradayReplayService {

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

    public ResponseDTO<QuantIntradayReplayVO> run(QuantIntradayReplayForm form) {
        Long employeeId = currentEmployeeId();
        QuantSecurityEntity security = quantMarketService.getSecurity(form.getSecurityId());
        QuantIntradayStrategyConfigEntity config = quantIntradayStrategyConfigService.active();
        QuantAdjustFactorSnapshotEntity basis = quantPriceBasisService.find(form.getSecurityId(), form.getTradeDate());
        if (basis == null) return ResponseDTO.userErrorParam("该交易日没有时点复权快照，禁止使用今天的数据重建历史回放");
        List<MinuteKlineVO> bars = quantMinuteBarService.list(form.getSecurityId(), form.getTradeDate(), config.getMainPeriod());
        if (bars.size() < 7) return ResponseDTO.userErrorParam("该交易日有效5分钟K不足7根，无法进行顺序回放");
        QuantSecurityEntity benchmark = resolveIntradayBenchmark(security);
        List<MinuteKlineVO> benchmarkBars = benchmark == null ? Collections.emptyList()
                : quantMinuteBarService.list(benchmark.getSecurityId(), form.getTradeDate(), config.getMainPeriod());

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
                    action, evaluation.getReasons().isEmpty() ? null : evaluation.getReasons().get(0), boughtToday);

            if (isBuy(action)) {
                run.setBuySignalCount(run.getBuySignalCount() + 1);
                if (!held && Boolean.TRUE.equals(decision.getExecutableFlag())) {
                    held = true; boughtToday = true;
                    run.setFirstBuyTime(decision.getFillTime()); run.setFirstBuyPrice(decision.getFillPrice());
                }
            } else if ("REDUCE_POSITION".equals(action)) {
                run.setReduceSignalCount(run.getReduceSignalCount() + 1);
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
        }
        run.setRunStatus("SUCCESS"); run.setFinishTime(LocalDateTime.now());
        run.setMessage("使用交易日PIT复权快照；信号、委托、成交三阶时序分离；成交仅引用下一根K，滑点按分钟流动性分级；A股当日买入不模拟卖出");
        quantIntradayReplayRunDao.updateById(run);
        return ResponseDTO.ok(toVO(run, security));
    }

    public List<QuantIntradayReplayRunEntity> history(int limit) {
        return quantIntradayReplayRunDao.selectList(new LambdaQueryWrapper<QuantIntradayReplayRunEntity>()
                .eq(QuantIntradayReplayRunEntity::getEmployeeId, currentEmployeeId())
                .orderByDesc(QuantIntradayReplayRunEntity::getRunId)
                .last("LIMIT " + Math.max(1, Math.min(100, limit))));
    }

    private QuantIntradayReplayDecisionEntity replayDecision(QuantIntradayReplayRunEntity run,
            QuantSecurityEntity security, QuantIntradayStrategyConfigEntity config, MinuteKlineVO signalBar,
            MinuteKlineVO fillBar, String action, String reason, boolean boughtToday) {
        QuantIntradayReplayDecisionEntity result = new QuantIntradayReplayDecisionEntity();
        LocalDateTime signalTime = end(signalBar);
        result.setRunId(run.getRunId()); result.setTraceId(traceId()); result.setSecurityId(security.getSecurityId());
        result.setSignalTime(signalTime); result.setSignalBarEnd(signalTime); result.setAction(action);
        result.setSignalPrice(signalBar.getClosePrice()); result.setReason(reason); result.setCreateTime(LocalDateTime.now());
        if (!quantIntradayDecisionEngine.isTradeReference(action)) {
            result.setTradability("NOT_APPLICABLE"); result.setExecutableFlag(false); return result;
        }
        if (isExit(action) && boughtToday) {
            result.setTradability("T_PLUS_ONE_BLOCKED"); result.setExecutableFlag(false);
            result.setReason(append(reason, "A股当日新买不可卖，仅保留退出风险信号")); return result;
        }
        if (fillBar == null || start(fillBar, config).isBefore(signalTime)) {
            result.setTradability("NO_NEXT_BAR"); result.setExecutableFlag(false);
            result.setReason(append(reason, "没有满足时序约束的下一根分钟K")); return result;
        }
        BigDecimal averageAmount = averageAmount(signalBar, fillBar);
        BigDecimal minimum = config.getMinAvgMinuteAmount() == null ? BigDecimal.ZERO : config.getMinAvgMinuteAmount();
        if (averageAmount.compareTo(minimum) < 0) {
            result.setTradability("LOW_LIQUIDITY"); result.setExecutableFlag(false);
            result.setReason(append(reason, "分钟成交额低于回放流动性门槛")); return result;
        }
        LocalDateTime orderTime = signalTime.plusSeconds(1);
        LocalDateTime fillTime = orderTime;
        result.setOrderTime(orderTime); result.setFillTime(fillTime); result.setFillBarStart(start(fillBar, config));
        result.setTradability("REPLAY_BAR_AVAILABLE"); result.setExecutableFlag(true);
        result.setFillPrice(slippedPrice(fillBar.getOpenPrice(), averageAmount, action));
        assertTimeline(result);
        return result;
    }

    private void assertTimeline(QuantIntradayReplayDecisionEntity value) {
        if (!value.getSignalTime().isBefore(value.getOrderTime()) || value.getOrderTime().isAfter(value.getFillTime())
                || value.getFillBarStart().isBefore(value.getSignalBarEnd())) {
            throw new BusinessException("回放时序不合法：必须满足 signalTime < orderTime <= fillTime 且 fillBarStart >= signalBarEnd");
        }
    }

    private BigDecimal slippedPrice(BigDecimal price, BigDecimal amount, String action) {
        if (price == null) return null;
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
        String code = security == null || security.getCode() == null ? "" : security.getCode().trim();
        String type = security == null || security.getSecurityType() == null ? "" : security.getSecurityType();
        String styleTag = security == null || security.getStyleTag() == null ? "" : security.getStyleTag().trim();
        String industryText = ((security == null || security.getIndustryName() == null ? "" : security.getIndustryName())
                + " " + (security == null || security.getConceptNames() == null ? "" : security.getConceptNames())).trim();
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        if ("ETF".equalsIgnoreCase(type)) {
            addBroadBenchmarkCandidates(candidates);
            return new ArrayList<>(candidates);
        }
        addIndustryBenchmarkCandidates(candidates, industryText);
        addStyleBenchmarkCandidates(candidates, code, styleTag);
        addBroadBenchmarkCandidates(candidates);
        return new ArrayList<>(candidates);
    }

    private void addIndustryBenchmarkCandidates(LinkedHashSet<String> candidates, String text) {
        if (containsAny(text, "银行")) addCandidates(candidates, "512800.SH", "515020.SH", "510300.SH");
        if (containsAny(text, "证券", "券商", "非银金融")) addCandidates(candidates, "512880.SH", "512000.SH", "510300.SH");
        if (containsAny(text, "半导体", "芯片", "集成电路")) addCandidates(candidates, "512480.SH", "159995.SZ", "588000.SH");
        if (containsAny(text, "医药", "医疗", "生物", "创新药")) addCandidates(candidates, "512010.SH", "159929.SZ", "510300.SH");
        if (containsAny(text, "军工", "国防")) addCandidates(candidates, "512660.SH", "510300.SH");
        if (containsAny(text, "新能源", "电池", "光伏", "锂电")) addCandidates(candidates, "516160.SH", "515790.SH", "159857.SZ", "510300.SH");
        if (containsAny(text, "白酒", "食品", "饮料", "消费")) addCandidates(candidates, "512690.SH", "515170.SH", "510300.SH");
        if (containsAny(text, "房地产", "地产")) addCandidates(candidates, "512200.SH", "510300.SH");
        if (containsAny(text, "有色", "煤炭", "钢铁", "资源")) addCandidates(candidates, "512400.SH", "515220.SH", "515210.SH", "510300.SH");
        if (containsAny(text, "传媒", "游戏", "影视")) addCandidates(candidates, "512980.SH", "516010.SH", "510500.SH");
        if (containsAny(text, "计算机", "软件", "人工智能", "数字", "信创")) addCandidates(candidates, "512720.SH", "159819.SZ", "515070.SH", "510500.SH");
    }

    private void addStyleBenchmarkCandidates(LinkedHashSet<String> candidates, String code, String styleTag) {
        if ("STAR".equalsIgnoreCase(styleTag) || code.startsWith("688")) addCandidates(candidates, "588000.SH", "510300.SH", "510500.SH");
        if ("CHINEXT".equalsIgnoreCase(styleTag) || code.startsWith("300") || code.startsWith("301")) addCandidates(candidates, "159915.SZ", "159919.SZ", "510300.SH");
        if ("BSE".equalsIgnoreCase(styleTag)) addCandidates(candidates, "510500.SH", "510300.SH");
        if (code.startsWith("002") || code.startsWith("003") || code.startsWith("00")) addCandidates(candidates, "159919.SZ", "510500.SH", "510300.SH");
    }

    private void addBroadBenchmarkCandidates(LinkedHashSet<String> candidates) {
        addCandidates(candidates, "510300.SH", "510500.SH", "159919.SZ");
    }

    private void addCandidates(LinkedHashSet<String> candidates, String... symbols) {
        if (symbols == null) return;
        for (String symbol : symbols) if (symbol != null && !symbol.trim().isEmpty()) candidates.add(symbol);
    }

    private boolean containsAny(String text, String... keywords) {
        if (text == null || text.trim().isEmpty() || keywords == null) return false;
        for (String keyword : keywords) if (keyword != null && !keyword.isEmpty() && text.contains(keyword)) return true;
        return false;
    }
    private LocalDateTime end(MinuteKlineVO bar) { return bar.getBarEnd() == null ? bar.getTime() : bar.getBarEnd(); }
    private LocalDateTime start(MinuteKlineVO bar, QuantIntradayStrategyConfigEntity config) {
        if (bar.getBarStart() != null) return bar.getBarStart();
        int period; try { period = Integer.parseInt(config.getMainPeriod()); } catch (Exception ignored) { period = 5; }
        return end(bar).minusMinutes(period);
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
        vo.setCloseReturnPct(run.getCloseReturnPct()); vo.setMessage(run.getMessage()); return vo;
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
