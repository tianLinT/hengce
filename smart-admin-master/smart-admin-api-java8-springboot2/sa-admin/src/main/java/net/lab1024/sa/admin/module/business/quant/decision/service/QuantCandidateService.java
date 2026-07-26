package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorFundFlowVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantFundFlowService;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.CandidateQuoteRowDTO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 量化候选池扫描实现。
 *
 * <p>使用本地前复权日K和按披露日对齐的本地财报进行综合评分，并把主力净流入板块作为独立共振提示；
 * 扫描过程不调用知兔，资金流也不会直接增加100分综合评分。</p>
 */
@Service
public class QuantCandidateService {

    private static final int HISTORY_COUNT = 80;
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    @Resource
    private QuantCandidateDao quantCandidateDao;
    @Resource
    private QuantDecisionEngine quantDecisionEngine;
    @Resource
    private QuantFundFlowService quantFundFlowService;
    @Resource
    private EastmoneyAnalysisClient eastmoneyAnalysisClient;
    @Resource
    private QuantStrategyVersionService quantStrategyVersionService;
    @Resource
    private QuantRiskGateService riskGateService;

    public ResponseDTO<CandidatePoolVO> scan(CandidateQueryForm form) {
        return scan(form, null);
    }

    public ResponseDTO<CandidatePoolVO> scan(CandidateQueryForm form, QuantFactorConfigEntity fixedConfig) {
        CandidateQueryForm query = form == null ? new CandidateQueryForm() : form;
        String securityType = StringUtils.defaultIfBlank(query.getSecurityType(), "STOCK");
        int minScore = query.getMinScore() == null ? 50 : query.getMinScore();
        int limit = query.getLimit() == null ? 20 : query.getLimit();
        BigDecimal minAverageAmount = query.getMinAverageAmount() == null ? BigDecimal.ZERO : query.getMinAverageAmount();

        if (fixedConfig == null && riskGateService != null) {
            Long activeVersionId = quantStrategyVersionService == null ? null : quantStrategyVersionService.list().stream()
                    .filter(item -> Boolean.TRUE.equals(item.getActiveFlag())).map(item -> item.getVersionId()).findFirst().orElse(null);
            QuantRiskGateService.EvaluationSnapshot gateSnapshot = riskGateService.evaluateCurrent("FACTOR_VERSION", activeVersionId);
            if (!gateSnapshot.getResult().isBuyAllowed()) {
                CandidatePoolVO blocked = new CandidatePoolVO();
                blocked.setQuoteDate(gateSnapshot.getLatestQuoteDate());
                blocked.setGeneratedTime(LocalDateTime.now());
                blocked.setScanScope("统一买入门禁已暂停候选生成");
                blocked.setDataNote("候选池未执行买入筛选；卖出、减仓和清仓等风险退出不受影响。");
                blocked.getDiagnostics().add("统一买入门禁已关闭：" + gateSnapshot.getResult().reasonText());
                return ResponseDTO.ok(blocked);
            }
        }

        List<CandidateQuoteRowDTO> rows = quantCandidateDao.selectRecentCandidateQuotes(HISTORY_COUNT);
        int dataQualityExcludedCount = quantCandidateDao.countQualityExcludedSecurities();
        Map<Long, List<CandidateQuoteRowDTO>> grouped = rows.stream().collect(Collectors.groupingBy(
                CandidateQuoteRowDTO::getSecurityId, LinkedHashMap::new, Collectors.toList()));
        LocalDate latestDate = grouped.values().stream().filter(list -> !list.isEmpty())
                .map(list -> list.get(list.size() - 1).getTradeDate()).max(LocalDate::compareTo).orElse(null);
        Map<String, FlowContext> flowMap = loadStrongFlowSecurities();

        List<QuantCandidateVO> qualified = new ArrayList<>();
        int scannedCount = 0;
        int insufficientHistoryCount = 0;
        int staleQuoteCount = 0;
        int excludedNameCount = 0;
        int lowLiquidityCount = 0;
        int insufficientMetricCount = 0;
        int belowScoreCount = 0;
        Integer highestScore = null;
        for (List<CandidateQuoteRowDTO> securityRows : grouped.values()) {
            if (securityRows.isEmpty()) continue;
            CandidateQuoteRowDTO info = securityRows.get(0);
            if (!matchesType(info.getSecurityType(), securityType)) continue;
            scannedCount++;
            if (securityRows.size() < 60) {
                insufficientHistoryCount++;
                continue;
            }
            LocalDate securityLatestDate = securityRows.get(securityRows.size() - 1).getTradeDate();
            if (latestDate == null || !latestDate.equals(securityLatestDate)) {
                staleQuoteCount++;
                continue;
            }
            if (excludedName(info.getSecurityName())) {
                excludedNameCount++;
                continue;
            }
            BigDecimal averageAmount20 = averageAmount(securityRows, 20);
            if (averageAmount20.compareTo(minAverageAmount) < 0) {
                lowLiquidityCount++;
                continue;
            }
            List<QuantDailyQuoteEntity> quotes = toQuotes(securityRows);
            QuantDecisionEngine.Metrics metrics = fixedConfig == null
                    ? quantDecisionEngine.evaluate(quotes, quotes.size() - 1, info.getSecurityType())
                    : quantDecisionEngine.evaluate(quotes, quotes.size() - 1, fixedConfig, info.getSecurityType());
            if (!metrics.isSufficient()) {
                insufficientMetricCount++;
                continue;
            }
            highestScore = highestScore == null ? metrics.getScore() : Math.max(highestScore, metrics.getScore());
            if (metrics.getScore() < minScore) {
                belowScoreCount++;
                continue;
            }
            qualified.add(buildCandidate(info, quotes, metrics, averageAmount20, flowMap.get(info.getSymbol())));
        }

        qualified.sort(Comparator.comparing(QuantCandidateVO::getTotalScore).reversed()
                .thenComparing(QuantCandidateVO::getSectorMainNetInflow, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuantCandidateVO::getAverageAmount20, Comparator.nullsLast(Comparator.reverseOrder())));
        int qualifiedCount = qualified.size();
        List<QuantCandidateVO> resultList = new ArrayList<>(qualified.subList(0, Math.min(limit, qualified.size())));
        for (int i = 0; i < resultList.size(); i++) resultList.get(i).setRank(i + 1);

        CandidatePoolVO result = new CandidatePoolVO();
        result.setQuoteDate(latestDate);
        result.setGeneratedTime(LocalDateTime.now());
        result.setLocalDataSecurityCount(grouped.size());
        result.setDataQualityExcludedCount(dataQualityExcludedCount);
        result.setScannedCount(scannedCount);
        result.setQualifiedCount(qualifiedCount);
        result.setInsufficientHistoryCount(insufficientHistoryCount);
        result.setStaleQuoteCount(staleQuoteCount);
        result.setExcludedNameCount(excludedNameCount);
        result.setLowLiquidityCount(lowLiquidityCount);
        result.setInsufficientMetricCount(insufficientMetricCount);
        result.setBelowScoreCount(belowScoreCount);
        result.setHighestScore(highestScore);
        result.setFundFlowAvailable(!flowMap.isEmpty());
        result.setScanScope("本地已有前复权日K的" + typeLabel(securityType));
        result.setDataNote("候选池按最新共同交易日计算，默认最低评分50分、最低成交额0；基本面只读取该日前已披露的本地财报，板块资金只作共振提示。结果不构成投资建议。");
        result.setDiagnostics(buildDiagnostics(grouped.size(), scannedCount, qualifiedCount, insufficientHistoryCount,
                staleQuoteCount, excludedNameCount, lowLiquidityCount, insufficientMetricCount, belowScoreCount,
                highestScore, latestDate, minScore, minAverageAmount));
        if (dataQualityExcludedCount > 0) {
            result.getDiagnostics().add(0, dataQualityExcludedCount + "只标的因数据未检查或质量不合格被候选池跳过，可到标的中心查看原因并重试");
        }
        result.setCandidates(resultList);
        return ResponseDTO.ok(result);
    }

    private List<String> buildDiagnostics(int localDataSecurityCount, int scannedCount, int qualifiedCount,
                                          int insufficientHistoryCount, int staleQuoteCount, int excludedNameCount,
                                          int lowLiquidityCount, int insufficientMetricCount, int belowScoreCount,
                                          Integer highestScore, LocalDate latestDate, int minScore,
                                          BigDecimal minAverageAmount) {
        List<String> result = new ArrayList<>();
        if (localDataSecurityCount == 0) {
            result.add("本地没有可用于候选扫描的前复权日K，请先到标的中心同步A股或ETF日K。");
        }
        if (localDataSecurityCount > 0 && scannedCount == 0) {
            result.add("当前标的类型下没有可扫描对象，可切换A股、ETF或全部后重试。");
        }
        if (latestDate == null) {
            result.add("未找到最新共同交易日，候选池无法判断日K是否新鲜。");
        }
        addDiagnostic(result, insufficientHistoryCount, "只标的日K不足60根");
        addDiagnostic(result, staleQuoteCount, "只标的不是最新共同交易日行情");
        addDiagnostic(result, excludedNameCount, "只标的因ST或退市名称被排除");
        addDiagnostic(result, lowLiquidityCount, "只标的低于20日日均成交额" + formatAmountForDiagnostic(minAverageAmount));
        addDiagnostic(result, insufficientMetricCount, "只标的关键技术指标不足，无法计算综合因子");
        if (belowScoreCount > 0) {
            result.add(belowScoreCount + "只标的低于最低评分" + minScore + "分");
        }
        if (highestScore != null) {
            result.add("本次可计算标的最高综合评分为" + highestScore + "分");
        }
        if (result.isEmpty()) {
            result.add(qualifiedCount > 0 ? "当前条件已有候选，可继续查看详细分析。" : "本次没有命中候选，可先把最低评分设为50、日均成交额设为0后复核本地数据。");
        }
        return result;
    }

    private void addDiagnostic(List<String> diagnostics, int count, String message) {
        if (count > 0) diagnostics.add(count + message);
    }

    private String formatAmountForDiagnostic(BigDecimal value) {
        if (value == null || value.signum() == 0) return "0";
        BigDecimal absolute = value.abs();
        if (absolute.compareTo(new BigDecimal("100000000")) >= 0) {
            return value.divide(new BigDecimal("100000000"), 2, RoundingMode.HALF_UP) + "亿";
        }
        return value.divide(new BigDecimal("10000"), 2, RoundingMode.HALF_UP) + "万";
    }

    private QuantCandidateVO buildCandidate(CandidateQuoteRowDTO info, List<QuantDailyQuoteEntity> quotes,
                                             QuantDecisionEngine.Metrics metrics, BigDecimal averageAmount20,
                                             FlowContext flow) {
        QuantCandidateVO result = new QuantCandidateVO();
        QuantDailyQuoteEntity latest = quotes.get(quotes.size() - 1);
        result.setSecurityId(info.getSecurityId());
        result.setSymbol(info.getSymbol());
        result.setSecurityName(info.getSecurityName());
        result.setSecurityType(info.getSecurityType());
        result.setMarket(info.getMarket());
        result.setQuoteDate(latest.getTradeDate());
        result.setClosePrice(price(latest.getClosePrice()));
        BigDecimal previousClose = latest.getPrevClose() == null && quotes.size() > 1
                ? quotes.get(quotes.size() - 2).getClosePrice() : latest.getPrevClose();
        result.setChangePct(previousClose == null ? null : percentRatio(latest.getClosePrice().subtract(previousClose), previousClose));
        result.setReturn20Pct(metrics.getReturn20() == null ? null : metrics.getReturn20().multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP));
        result.setAverageAmount20(averageAmount20.setScale(2, RoundingMode.HALF_UP));
        result.setTotalScore(metrics.getScore());
        result.setTrendScore(factorScore(metrics, "TREND"));
        result.setMomentumScore(factorScore(metrics, "MOMENTUM"));
        result.setVolumeScore(factorScore(metrics, "VOLUME"));
        result.setRiskScore(factorScore(metrics, "RISK"));
        result.setStabilityScore(factorScore(metrics, "STABILITY"));
        result.setFundamentalScore(factorScore(metrics, "FUNDAMENTAL"));
        result.setCandidateLevel(metrics.getScore() >= 80 ? "重点关注" : metrics.getScore() >= 75 ? "参考买入" : "等待确认");
        int riskMaxScore = factorMaxScore(metrics, "RISK");
        double riskRatio = riskMaxScore == 0 ? 0 : (double) result.getRiskScore() / riskMaxScore;
        result.setRiskLevel(riskRatio >= 0.8 ? "较低" : riskRatio >= 0.5 ? "中等" : "较高");
        BigDecimal atr = metrics.getAtr14() == null ? latest.getClosePrice().multiply(new BigDecimal("0.03")) : metrics.getAtr14();
        result.setEntryLow(price(latest.getClosePrice().subtract(atr.multiply(new BigDecimal("0.50")))));
        result.setEntryHigh(price(latest.getClosePrice().add(atr.multiply(new BigDecimal("0.25")))));
        result.setStopLoss(price(latest.getClosePrice().subtract(atr.multiply(new BigDecimal("2"))).max(latest.getClosePrice().multiply(new BigDecimal("0.85")))));
        result.setTargetPrice(price(latest.getClosePrice().add(atr.multiply(new BigDecimal("3")))));
        result.getReasons().add("量价与基本面综合评分" + metrics.getScore() + "分");
        result.getReasons().add("趋势" + result.getTrendScore() + "/" + factorMaxScore(metrics, "TREND")
                + "，动量" + result.getMomentumScore() + "/" + factorMaxScore(metrics, "MOMENTUM")
                + "，量价" + result.getVolumeScore() + "/" + factorMaxScore(metrics, "VOLUME"));
        if (metrics.isFundamentalAvailable()) {
            result.getReasons().add("基本面" + result.getFundamentalScore() + "/" + factorMaxScore(metrics, "FUNDAMENTAL")
                    + "，仅使用" + metrics.getFinancialDisclosureDate() + "前已公开财报");
        } else if (factorMaxScore(metrics, "FUNDAMENTAL") == 0) {
            result.getReasons().add("无可用财报或ETF不适用，基本面权重已自动回配技术因子，不作零分惩罚");
        }
        if (flow != null) {
            result.setStrongFlowSector(flow.sectorName);
            result.setSectorMainNetInflow(flow.mainNetInflow);
            result.setCapitalFlowStatus("强势流入板块共振");
            result.getReasons().add("所属“" + flow.sectorName + "”位于主力净流入前列");
        } else {
            result.setCapitalFlowStatus("未匹配强流入板块");
        }
        if (metrics.getRsi14() != null && metrics.getRsi14().compareTo(new BigDecimal("70")) > 0) {
            result.getRisks().add("RSI14超过70，短线存在过热风险");
        }
        BigDecimal atrPct = metrics.getAtr14() == null ? BigDecimal.ZERO
                : metrics.getAtr14().divide(latest.getClosePrice(), 8, RoundingMode.HALF_UP);
        if (atrPct.compareTo(new BigDecimal("0.04")) > 0) {
            result.getRisks().add("ATR波动率超过4%，价格波动较大");
        }
        if (flow == null) result.getRisks().add("未匹配当前主力净流入前列板块");
        if (result.getRisks().isEmpty()) result.getRisks().add("仍需核对公告、市场环境和次日成交条件");
        return result;
    }

    private Map<String, FlowContext> loadStrongFlowSecurities() {
        Map<String, FlowContext> result = new HashMap<>();
        try {
            for (SectorFundFlowVO sector : quantFundFlowService.topInflowSectors(8)) {
                for (ThemeSecurityVO security : eastmoneyAnalysisClient.getSectorSecurities(sector.getSectorCode(), sector.getSectorName(), 100)) {
                    result.putIfAbsent(security.getSymbol(), new FlowContext(sector.getSectorName(), sector.getMainNetInflow()));
                }
            }
        } catch (Exception ignored) {
            return new HashMap<>();
        }
        return result;
    }

    private List<QuantDailyQuoteEntity> toQuotes(List<CandidateQuoteRowDTO> rows) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (CandidateQuoteRowDTO row : rows) {
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setSecurityId(row.getSecurityId());
            quote.setTradeDate(row.getTradeDate());
            quote.setOpenPrice(row.getOpenPrice());
            quote.setHighPrice(row.getHighPrice());
            quote.setLowPrice(row.getLowPrice());
            quote.setClosePrice(row.getClosePrice());
            quote.setPrevClose(row.getPrevClose());
            quote.setVolume(row.getVolume());
            quote.setAmount(row.getAmount());
            result.add(quote);
        }
        return result;
    }

    private BigDecimal averageAmount(List<CandidateQuoteRowDTO> rows, int period) {
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (int i = Math.max(0, rows.size() - period); i < rows.size(); i++) {
            if (rows.get(i).getAmount() != null) {
                total = total.add(rows.get(i).getAmount());
                count++;
            }
        }
        return count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    private int factorScore(QuantDecisionEngine.Metrics metrics, String factorCode) {
        return metrics.getFactors().stream().filter(item -> factorCode.equals(item.getFactorCode()))
                .map(FactorScoreVO::getScore).findFirst().orElse(0);
    }

    private int factorMaxScore(QuantDecisionEngine.Metrics metrics, String factorCode) {
        return metrics.getFactors().stream().filter(item -> factorCode.equals(item.getFactorCode()))
                .map(FactorScoreVO::getMaxScore).findFirst().orElse(0);
    }

    private boolean matchesType(String actual, String expected) {
        return "ALL".equals(expected) || StringUtils.equalsIgnoreCase(actual, expected);
    }

    private boolean excludedName(String name) {
        String value = StringUtils.defaultString(name).toUpperCase();
        return value.contains("ST") || value.contains("退");
    }

    private String typeLabel(String type) {
        if ("STOCK".equals(type)) return "A股";
        if ("ETF".equals(type)) return "ETF";
        return "A股及ETF";
    }

    private BigDecimal percentRatio(BigDecimal value, BigDecimal base) {
        if (value == null || base == null || base.signum() == 0) return null;
        return value.multiply(ONE_HUNDRED).divide(base, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal price(BigDecimal value) {
        return value == null ? null : value.max(BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP);
    }

    private static class FlowContext {
        private final String sectorName;
        private final BigDecimal mainNetInflow;

        private FlowContext(String sectorName, BigDecimal mainNetInflow) {
            this.sectorName = sectorName;
            this.mainNetInflow = mainNetInflow;
        }
    }
}
