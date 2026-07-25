package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorFundFlowVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantFundFlowService;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.CandidateQuoteRowDTO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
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
 * <p>使用本地前复权日K进行全量技术评分，并把主力净流入板块作为独立共振提示；
 * 资金流不会直接改变100分技术评分。</p>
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

    public ResponseDTO<CandidatePoolVO> scan(CandidateQueryForm form) {
        List<CandidateQuoteRowDTO> rows = quantCandidateDao.selectRecentCandidateQuotes(HISTORY_COUNT);
        Map<Long, List<CandidateQuoteRowDTO>> grouped = rows.stream().collect(Collectors.groupingBy(
                CandidateQuoteRowDTO::getSecurityId, LinkedHashMap::new, Collectors.toList()));
        LocalDate latestDate = grouped.values().stream().filter(list -> !list.isEmpty())
                .map(list -> list.get(list.size() - 1).getTradeDate()).max(LocalDate::compareTo).orElse(null);
        Map<String, FlowContext> flowMap = loadStrongFlowSecurities();

        List<QuantCandidateVO> qualified = new ArrayList<>();
        int scannedCount = 0;
        for (List<CandidateQuoteRowDTO> securityRows : grouped.values()) {
            if (securityRows.isEmpty()) continue;
            CandidateQuoteRowDTO info = securityRows.get(0);
            if (!matchesType(info.getSecurityType(), form.getSecurityType())) continue;
            scannedCount++;
            if (securityRows.size() < 60 || latestDate == null
                    || !latestDate.equals(securityRows.get(securityRows.size() - 1).getTradeDate())
                    || excludedName(info.getSecurityName())) {
                continue;
            }
            BigDecimal averageAmount20 = averageAmount(securityRows, 20);
            if (averageAmount20.compareTo(form.getMinAverageAmount()) < 0) continue;
            List<QuantDailyQuoteEntity> quotes = toQuotes(securityRows);
            QuantDecisionEngine.Metrics metrics = quantDecisionEngine.evaluate(quotes, quotes.size() - 1);
            if (!metrics.isSufficient() || metrics.getScore() < form.getMinScore()) continue;
            qualified.add(buildCandidate(info, quotes, metrics, averageAmount20, flowMap.get(info.getSymbol())));
        }

        qualified.sort(Comparator.comparing(QuantCandidateVO::getTotalScore).reversed()
                .thenComparing(QuantCandidateVO::getSectorMainNetInflow, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuantCandidateVO::getAverageAmount20, Comparator.nullsLast(Comparator.reverseOrder())));
        int qualifiedCount = qualified.size();
        List<QuantCandidateVO> resultList = new ArrayList<>(qualified.subList(0, Math.min(form.getLimit(), qualified.size())));
        for (int i = 0; i < resultList.size(); i++) resultList.get(i).setRank(i + 1);

        CandidatePoolVO result = new CandidatePoolVO();
        result.setQuoteDate(latestDate);
        result.setGeneratedTime(LocalDateTime.now());
        result.setScannedCount(scannedCount);
        result.setQualifiedCount(qualifiedCount);
        result.setFundFlowAvailable(!flowMap.isEmpty());
        result.setScanScope("本地已有前复权日K的" + typeLabel(form.getSecurityType()));
        result.setDataNote("候选池按最新共同交易日计算，过滤ST/退市、日K不足60根和低于最低日均成交额的标的；板块资金只作为共振提示，不直接增加技术评分。结果不构成投资建议。");
        result.setCandidates(resultList);
        return ResponseDTO.ok(result);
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
        result.setCandidateLevel(metrics.getScore() >= 80 ? "重点关注" : metrics.getScore() >= 75 ? "参考买入" : "等待确认");
        result.setRiskLevel(result.getRiskScore() >= 16 ? "较低" : result.getRiskScore() >= 10 ? "中等" : "较高");
        BigDecimal atr = metrics.getAtr14() == null ? latest.getClosePrice().multiply(new BigDecimal("0.03")) : metrics.getAtr14();
        result.setEntryLow(price(latest.getClosePrice().subtract(atr.multiply(new BigDecimal("0.50")))));
        result.setEntryHigh(price(latest.getClosePrice().add(atr.multiply(new BigDecimal("0.25")))));
        result.setStopLoss(price(latest.getClosePrice().subtract(atr.multiply(new BigDecimal("2"))).max(latest.getClosePrice().multiply(new BigDecimal("0.85")))));
        result.setTargetPrice(price(latest.getClosePrice().add(atr.multiply(new BigDecimal("3")))));
        result.getReasons().add("技术量价综合评分" + metrics.getScore() + "分");
        result.getReasons().add("趋势" + result.getTrendScore() + "/30，动量" + result.getMomentumScore() + "/20，量价" + result.getVolumeScore() + "/15");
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
