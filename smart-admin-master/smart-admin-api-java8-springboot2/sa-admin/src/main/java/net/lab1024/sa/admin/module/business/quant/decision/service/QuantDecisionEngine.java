package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialMetricService;
import org.springframework.stereotype.Component;
import javax.annotation.Resource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 量化综合评分引擎。
 *
 * <p>从本地日K计算五类技术因子，并按披露日读取本地标准化财报计算基本面因子；
 * 不在评分过程中访问外部数据源。</p>
 */
@Component
public class QuantDecisionEngine {

    @Resource
    private QuantFactorConfigService factorConfigService;
    @Resource
    private QuantFinancialMetricService financialMetricService;
    @Resource
    private QuantFundamentalFactorScorer fundamentalFactorScorer = new QuantFundamentalFactorScorer();

    public Metrics evaluate(List<QuantDailyQuoteEntity> quotes, int index) {
        return evaluate(quotes, index, factorConfigService.getConfig());
    }

    public Metrics evaluate(List<QuantDailyQuoteEntity> quotes, int index, String securityType) {
        return evaluate(quotes, index, factorConfigService.getConfig(), securityType);
    }

    public Metrics evaluate(List<QuantDailyQuoteEntity> quotes, int index, QuantFactorConfigEntity config) {
        return evaluate(quotes, index, config, null);
    }

    public Metrics evaluate(List<QuantDailyQuoteEntity> quotes, int index, QuantFactorConfigEntity config,
                            String securityType) {
        Metrics metrics = new Metrics();
        if (quotes == null || index < 59 || index >= quotes.size()) {
            return metrics;
        }
        if (!hasCompleteTechnicalInput(quotes, index)) {
            return metrics;
        }
        BigDecimal close = quotes.get(index).getClosePrice();

        metrics.setClose(close);
        metrics.setMa20(sma(quotes, index, 20));
        metrics.setMa60(sma(quotes, index, 60));
        metrics.setRsi14(rsi(quotes, index, 14));
        metrics.setAtr14(atr(quotes, index, 14));
        metrics.setReturn5(returnPct(quotes, index, 5));
        metrics.setReturn20(returnPct(quotes, index, 20));
        metrics.setVolumeRatio(volumeRatio(quotes, index));
        metrics.setDrawdown20(drawdown(quotes, index, 20));
        if (!hasCompleteTechnicalEvidence(metrics)) {
            return metrics;
        }
        metrics.setSufficient(true);

        int[] configuredTechnicalWeights = {
                weight(config.getTrendWeight()), weight(config.getMomentumWeight()), weight(config.getVolumeWeight()),
                weight(config.getRiskWeight()), weight(config.getStabilityWeight())
        };
        int fundamentalWeight = weight(config.getFundamentalWeight());
        QuantFinancialMetricEntity financialMetric = null;
        QuantFundamentalFactorScorer.ScoreResult fundamental = null;
        boolean stockSecurity = securityType == null || securityType.trim().isEmpty() || "STOCK".equalsIgnoreCase(securityType);
        if (fundamentalWeight > 0 && stockSecurity && financialMetricService != null) {
            financialMetric = financialMetricService.findLatestAvailable(quotes.get(index).getSecurityId(), quotes.get(index).getTradeDate());
            fundamental = fundamentalFactorScorer.score(financialMetric);
            if (fundamental != null) {
                metrics.setFundamentalModelCode(fundamental.getModelCode());
                metrics.setFundamentalModelName(fundamental.getModelName());
            }
        }
        boolean fundamentalAvailable = fundamental != null && fundamental.isAvailable();
        int[] effectiveTechnicalWeights = fundamentalAvailable
                ? configuredTechnicalWeights : normalizeWeights(configuredTechnicalWeights, 100);

        int trendRawScore = 0;
        if (greater(close, metrics.getMa20())) trendRawScore += 12;
        if (greater(close, metrics.getMa60())) trendRawScore += 10;
        if (greater(metrics.getMa20(), metrics.getMa60())) trendRawScore += 8;
        metrics.getRawFactorScores().put("TREND", trendRawScore);
        metrics.getRawFactorMaxScores().put("TREND", 30);
        String trendStatus = trendRawScore >= 25 ? "强" : trendRawScore >= 15 ? "中性" : "弱";
        int trendScore = weightedScore(trendRawScore, 30, effectiveTechnicalWeights[0]);
        metrics.getFactors().add(new FactorScoreVO("TREND", "趋势", trendScore, effectiveTechnicalWeights[0], trendStatus,
                "现价、MA20与MA60的多周期排列", percent(distancePct(close, metrics.getMa60()))));

        int momentumRawScore = momentumScore(metrics.getRsi14(), metrics.getReturn20());
        metrics.getRawFactorScores().put("MOMENTUM", momentumRawScore);
        metrics.getRawFactorMaxScores().put("MOMENTUM", 20);
        String momentumStatus = momentumRawScore >= 16 ? "强" : momentumRawScore >= 10 ? "中性" : "弱";
        int momentumScore = weightedScore(momentumRawScore, 20, effectiveTechnicalWeights[1]);
        metrics.getFactors().add(new FactorScoreVO("MOMENTUM", "动量", momentumScore, effectiveTechnicalWeights[1], momentumStatus,
                "RSI14与近20日涨跌幅", percent(metrics.getReturn20())));

        int volumeRawScore = volumeScore(metrics.getVolumeRatio(), metrics.getReturn20());
        metrics.getRawFactorScores().put("VOLUME", volumeRawScore);
        metrics.getRawFactorMaxScores().put("VOLUME", 15);
        String volumeStatus = volumeRawScore >= 12 ? "配合" : volumeRawScore >= 7 ? "一般" : "不足";
        int volumeScore = weightedScore(volumeRawScore, 15, effectiveTechnicalWeights[2]);
        metrics.getFactors().add(new FactorScoreVO("VOLUME", "量价", volumeScore, effectiveTechnicalWeights[2], volumeStatus,
                "近5日与20日平均成交量之比", decimal(metrics.getVolumeRatio(), 2)));

        BigDecimal atrPct = ratio(metrics.getAtr14(), close);
        int riskRawScore = riskScore(atrPct, metrics.getDrawdown20());
        metrics.getRawFactorScores().put("RISK", riskRawScore);
        metrics.getRawFactorMaxScores().put("RISK", 20);
        String riskStatus = riskRawScore >= 16 ? "低波动" : riskRawScore >= 10 ? "中等" : "高波动";
        int riskScore = weightedScore(riskRawScore, 20, effectiveTechnicalWeights[3]);
        metrics.getFactors().add(new FactorScoreVO("RISK", "波动风险", riskScore, effectiveTechnicalWeights[3], riskStatus,
                "ATR14与近20日回撤", percent(atrPct)));

        int qualityRawScore = qualityScore(quotes, index);
        metrics.getRawFactorScores().put("STABILITY", qualityRawScore);
        metrics.getRawFactorMaxScores().put("STABILITY", 15);
        String qualityStatus = qualityRawScore >= 12 ? "稳定" : qualityRawScore >= 8 ? "一般" : "不稳定";
        int qualityScore = weightedScore(qualityRawScore, 15, effectiveTechnicalWeights[4]);
        metrics.getFactors().add(new FactorScoreVO("STABILITY", "走势稳定性", qualityScore, effectiveTechnicalWeights[4], qualityStatus,
                "近20日上涨天数与价格连续性", BigDecimal.valueOf(upDayRatio(quotes, index, 20) * 100).setScale(2, RoundingMode.HALF_UP)));

        int fundamentalScore = 0;
        if (fundamentalWeight > 0) {
            String status = fundamentalAvailable ? fundamental.getStatus()
                    : fundamental != null && financialMetric != null ? fundamental.getStatus()
                    : stockSecurity ? "暂无可用财报" : "非股票不适用";
            String description = fundamentalAvailable
                    ? financialMetric.getReportDate() + "报告期，" + financialMetric.getDisclosureDate() + "披露；" + fundamental.getDescription()
                    : fundamental != null && financialMetric != null
                    ? financialMetric.getReportDate() + "报告期，" + financialMetric.getDisclosureDate()
                        + "披露；" + fundamental.getDescription() + "，基本面权重已回配技术因子"
                    : stockSecurity ? "缺少在评分日前已披露的有效财报，不作零分惩罚"
                    : "ETF、可转债等非股票标的不强行使用财报基本面，基本面权重自动回配技术因子";
            int maxScore = fundamentalAvailable ? fundamentalWeight : 0;
            fundamentalScore = fundamentalAvailable ? weightedScore(fundamental.getRawScore(), 100, fundamentalWeight) : 0;
            if (fundamentalAvailable) {
                metrics.getRawFactorScores().put("FUNDAMENTAL", fundamental.getRawScore());
                metrics.getRawFactorMaxScores().put("FUNDAMENTAL", 100);
            }
            metrics.getFactors().add(new FactorScoreVO("FUNDAMENTAL", "基本面", fundamentalScore, maxScore, status,
                    description, financialMetric == null ? null : financialMetric.getRoePct()));
            metrics.setFundamentalAvailable(fundamentalAvailable);
            metrics.setFinancialReportDate(financialMetric == null ? null : financialMetric.getReportDate());
            metrics.setFinancialDisclosureDate(financialMetric == null ? null : financialMetric.getDisclosureDate());
        }

        metrics.setScore(trendScore + momentumScore + volumeScore + riskScore + qualityScore + fundamentalScore);
        return metrics;
    }

    private int weight(Integer value) {
        return value == null ? 0 : Math.max(0, value);
    }

    /** 缺失行情不能按数值零参与评分，否则空 ATR/回撤会被误判成最低风险。 */
    private boolean hasCompleteTechnicalInput(List<QuantDailyQuoteEntity> quotes, int index) {
        QuantDailyQuoteEntity quote = quotes.get(index);
        if (quote == null || quote.getOpenPrice() == null || quote.getOpenPrice().signum() <= 0) {
            return false;
        }
        for (int i = index - 59; i <= index; i++) {
            QuantDailyQuoteEntity historical = quotes.get(i);
            if (historical == null) return false;
            if (historical.getTradeDate() == null) return false;
            if (i > index - 59) {
                QuantDailyQuoteEntity previous = quotes.get(i - 1);
                if (previous == null || previous.getTradeDate() == null
                        || !historical.getTradeDate().isAfter(previous.getTradeDate())) return false;
            }
            BigDecimal historicalClose = historical.getClosePrice();
            if (historicalClose == null || historicalClose.signum() <= 0) return false;
        }
        for (int i = index - 19; i <= index; i++) {
            QuantDailyQuoteEntity historical = quotes.get(i);
            Long historicalVolume = historical.getVolume();
            if (historicalVolume == null || historicalVolume <= 0) return false;
            BigDecimal high = historical.getHighPrice();
            BigDecimal low = historical.getLowPrice();
            BigDecimal historicalClose = historical.getClosePrice();
            if (high == null || low == null || high.signum() <= 0 || low.signum() <= 0
                    || high.compareTo(low) < 0 || high.compareTo(historicalClose) < 0
                    || low.compareTo(historicalClose) > 0) return false;
        }
        if (quote.getHighPrice().compareTo(quote.getOpenPrice()) < 0
                || quote.getLowPrice().compareTo(quote.getOpenPrice()) > 0) return false;
        return true;
    }

    private boolean hasCompleteTechnicalEvidence(Metrics metrics) {
        return metrics.getMa20() != null && metrics.getMa60() != null && metrics.getRsi14() != null
                && metrics.getAtr14() != null && metrics.getReturn5() != null && metrics.getReturn20() != null
                && metrics.getVolumeRatio() != null && metrics.getDrawdown20() != null;
    }

    private int[] normalizeWeights(int[] source, int target) {
        int[] result = new int[source.length];
        double[] fractions = new double[source.length];
        int total = 0;
        for (int value : source) total += Math.max(0, value);
        if (total == 0) return result;
        int assigned = 0;
        for (int i = 0; i < source.length; i++) {
            double exact = (double) Math.max(0, source[i]) * target / total;
            result[i] = (int) Math.floor(exact);
            fractions[i] = exact - result[i];
            assigned += result[i];
        }
        while (assigned < target) {
            int best = 0;
            for (int i = 1; i < fractions.length; i++) {
                if (fractions[i] > fractions[best]) best = i;
            }
            result[best]++;
            fractions[best] = -1;
            assigned++;
        }
        return result;
    }

    private int weightedScore(int rawScore, int rawMax, int configuredWeight) {
        return (int) Math.round((double) rawScore * configuredWeight / rawMax);
    }

    private int momentumScore(BigDecimal rsi, BigDecimal return20) {
        int score = 0;
        double rsiValue = value(rsi);
        if (rsiValue >= 50 && rsiValue <= 68) score += 10;
        else if (rsiValue >= 40 && rsiValue < 50) score += 7;
        else if (rsiValue >= 30 && rsiValue < 40) score += 4;
        else if (rsiValue > 68 && rsiValue <= 75) score += 5;
        else if (rsiValue < 30) score += 2;

        double change = value(return20);
        if (change > 0 && change <= 0.15) score += 10;
        else if (change > 0.15 && change <= 0.25) score += 7;
        else if (change >= -0.05) score += 4;
        return score;
    }

    private int volumeScore(BigDecimal volumeRatio, BigDecimal return20) {
        double ratio = value(volumeRatio);
        double change = value(return20);
        if (change < 0 && ratio >= 1) return ratio > 2 ? 1 : 3;
        int score = ratio >= 1 && ratio <= 2 ? 10 : ratio > 2 ? 6 : ratio >= 0.7 ? 6 : 3;
        if (change > 0 && ratio >= 1) score += 5;
        return Math.min(score, 15);
    }

    private int riskScore(BigDecimal atrPct, BigDecimal drawdown20) {
        double atr = value(atrPct);
        int score = atr <= 0.02 ? 10 : atr <= 0.04 ? 7 : atr <= 0.06 ? 4 : 1;
        double drawdown = value(drawdown20);
        score += drawdown >= -0.05 ? 10 : drawdown >= -0.10 ? 7 : drawdown >= -0.20 ? 3 : 0;
        return score;
    }

    private int qualityScore(List<QuantDailyQuoteEntity> quotes, int index) {
        double ratio = upDayRatio(quotes, index, 20);
        int score = ratio >= 0.55 && ratio <= 0.75 ? 10 : ratio >= 0.45 ? 7 : 4;
        BigDecimal ma5 = sma(quotes, index, 5);
        BigDecimal ma10 = sma(quotes, index, 10);
        if (greater(ma5, ma10)) score += 5;
        return Math.min(score, 15);
    }

    private double upDayRatio(List<QuantDailyQuoteEntity> quotes, int index, int period) {
        int up = 0;
        int total = 0;
        for (int i = Math.max(1, index - period + 1); i <= index; i++) {
            BigDecimal current = quotes.get(i).getClosePrice();
            BigDecimal previous = quotes.get(i - 1).getClosePrice();
            if (current == null || previous == null) continue;
            total++;
            if (current.compareTo(previous) > 0) up++;
        }
        return total == 0 ? 0 : (double) up / total;
    }

    private BigDecimal sma(List<QuantDailyQuoteEntity> quotes, int index, int period) {
        if (index < period - 1) return null;
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = index - period + 1; i <= index; i++) {
            BigDecimal close = quotes.get(i).getClosePrice();
            if (close == null) return null;
            sum = sum.add(close);
        }
        return sum.divide(BigDecimal.valueOf(period), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal rsi(List<QuantDailyQuoteEntity> quotes, int index, int period) {
        if (index < period) return null;
        BigDecimal gain = BigDecimal.ZERO;
        BigDecimal loss = BigDecimal.ZERO;
        for (int i = index - period + 1; i <= index; i++) {
            BigDecimal current = quotes.get(i).getClosePrice();
            BigDecimal previous = quotes.get(i - 1).getClosePrice();
            if (current == null || previous == null) return null;
            BigDecimal change = current.subtract(previous);
            if (change.signum() > 0) gain = gain.add(change);
            else loss = loss.add(change.abs());
        }
        if (loss.signum() == 0) return BigDecimal.valueOf(100);
        BigDecimal rs = gain.divide(loss, 8, RoundingMode.HALF_UP);
        return BigDecimal.valueOf(100).subtract(BigDecimal.valueOf(100)
                .divide(BigDecimal.ONE.add(rs), 4, RoundingMode.HALF_UP));
    }

    private BigDecimal atr(List<QuantDailyQuoteEntity> quotes, int index, int period) {
        if (index < period) return null;
        BigDecimal total = BigDecimal.ZERO;
        for (int i = index - period + 1; i <= index; i++) {
            QuantDailyQuoteEntity current = quotes.get(i);
            BigDecimal previousClose = quotes.get(i - 1).getClosePrice();
            if (current.getHighPrice() == null || current.getLowPrice() == null || previousClose == null) return null;
            BigDecimal range = current.getHighPrice().subtract(current.getLowPrice()).abs();
            BigDecimal highGap = current.getHighPrice().subtract(previousClose).abs();
            BigDecimal lowGap = current.getLowPrice().subtract(previousClose).abs();
            total = total.add(range.max(highGap).max(lowGap));
        }
        return total.divide(BigDecimal.valueOf(period), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal volumeRatio(List<QuantDailyQuoteEntity> quotes, int index) {
        if (index < 19) return null;
        BigDecimal sum5 = BigDecimal.ZERO;
        BigDecimal sum20 = BigDecimal.ZERO;
        for (int i = index - 19; i <= index; i++) {
            Long volume = quotes.get(i).getVolume();
            if (volume == null) return null;
            BigDecimal value = BigDecimal.valueOf(volume);
            sum20 = sum20.add(value);
            if (i > index - 5) sum5 = sum5.add(value);
        }
        BigDecimal avg20 = sum20.divide(BigDecimal.valueOf(20), 8, RoundingMode.HALF_UP);
        return avg20.signum() == 0 ? null : sum5.divide(BigDecimal.valueOf(5), 8, RoundingMode.HALF_UP)
                .divide(avg20, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal returnPct(List<QuantDailyQuoteEntity> quotes, int index, int period) {
        if (index < period) return null;
        BigDecimal start = quotes.get(index - period).getClosePrice();
        BigDecimal end = quotes.get(index).getClosePrice();
        return start == null || start.signum() == 0 || end == null ? null : end.divide(start, 8, RoundingMode.HALF_UP).subtract(BigDecimal.ONE);
    }

    private BigDecimal drawdown(List<QuantDailyQuoteEntity> quotes, int index, int period) {
        BigDecimal high = null;
        for (int i = Math.max(0, index - period + 1); i <= index; i++) {
            BigDecimal price = quotes.get(i).getHighPrice();
            if (price != null && (high == null || price.compareTo(high) > 0)) high = price;
        }
        BigDecimal close = quotes.get(index).getClosePrice();
        return high == null || high.signum() == 0 || close == null ? null : close.divide(high, 8, RoundingMode.HALF_UP).subtract(BigDecimal.ONE);
    }

    private BigDecimal distancePct(BigDecimal value, BigDecimal base) {
        return value == null || base == null || base.signum() == 0 ? null : value.divide(base, 8, RoundingMode.HALF_UP).subtract(BigDecimal.ONE);
    }

    private BigDecimal ratio(BigDecimal value, BigDecimal base) {
        return value == null || base == null || base.signum() == 0 ? null : value.divide(base, 8, RoundingMode.HALF_UP);
    }

    private boolean greater(BigDecimal left, BigDecimal right) {
        return left != null && right != null && left.compareTo(right) > 0;
    }

    private double value(BigDecimal value) {
        return value == null ? 0 : value.doubleValue();
    }

    private BigDecimal percent(BigDecimal ratio) {
        return ratio == null ? null : ratio.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP);
    }

    @Data
    public static class Metrics {
        private boolean sufficient;
        private int score;
        private BigDecimal close;
        private BigDecimal ma20;
        private BigDecimal ma60;
        private BigDecimal rsi14;
        private BigDecimal atr14;
        private BigDecimal return5;
        private BigDecimal return20;
        private BigDecimal volumeRatio;
        private BigDecimal drawdown20;
        private boolean fundamentalAvailable;
        private java.time.LocalDate financialReportDate;
        private java.time.LocalDate financialDisclosureDate;
        private String fundamentalModelCode;
        private String fundamentalModelName;
        /** Independent technical scores used by research validation, unaffected by production weights. */
        private Map<String, Integer> rawFactorScores = new LinkedHashMap<>();
        private Map<String, Integer> rawFactorMaxScores = new LinkedHashMap<>();
        private List<FactorScoreVO> factors = new ArrayList<>();
    }
}


