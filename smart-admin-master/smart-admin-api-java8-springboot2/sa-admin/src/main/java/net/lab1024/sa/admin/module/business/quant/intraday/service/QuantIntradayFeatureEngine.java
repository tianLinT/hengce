package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayFeatureVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 盘中分钟特征纯计算引擎，不访问数据库和远端行情。 */
@Component
public class QuantIntradayFeatureEngine {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    public QuantIntradayFeatureVO evaluate(List<MinuteKlineVO> source, QuantIntradayStrategyConfigEntity config) {
        return evaluate(source, null, null, null, config);
    }

    public QuantIntradayFeatureVO evaluate(List<MinuteKlineVO> source, List<MinuteKlineVO> benchmarkSource,
                                           String benchmarkSymbol, String benchmarkName,
                                           QuantIntradayStrategyConfigEntity config) {
        QuantIntradayFeatureVO result = new QuantIntradayFeatureVO();
        List<MinuteKlineVO> bars = validBars(source, result);
        result.setBarCount(bars.size());
        if (bars.isEmpty()) return insufficient(result, "NO_DATA", "没有可用的已完成分钟K");
        result.setLastBarTime(bars.get(bars.size() - 1).getTime());
        result.setCurrentPrice(bars.get(bars.size() - 1).getClosePrice());
        int minutePeriod = period(config);
        if (hasUnexpectedGap(bars, minutePeriod)) return insufficient(result, "MISSING_BARS", "分钟K存在非午间休市缺口");
        int minimum = Math.max(6, value(config.getConfirmBars(), 2) + 3);
        if (bars.size() < minimum) return insufficient(result, "INSUFFICIENT_BARS", "至少需要" + minimum + "根已完成分钟K");

        BigDecimal vwap = vwap(bars, bars.size());
        BigDecimal earlyVwap = vwap(bars, Math.max(1, bars.size() / 2));
        BigDecimal ema5 = ema(bars, 5);
        BigDecimal ema10 = ema(bars, 10);
        MacdValues macd = macd(bars);
        if (macd != null) {
            result.setMacd(scale(macd.value, 6));
            result.setMacdSignal(scale(macd.signal, 6));
            result.setMacdHistogram(scale(macd.histogram, 6));
        }
        KdjValues kdj = kdj(bars, 9);
        if (kdj != null) {
            result.setKdjK(scale(kdj.k, 4));
            result.setKdjD(scale(kdj.d, 4));
            result.setKdjJ(scale(kdj.j, 4));
        }
        BollingerValues bollinger = bollinger(bars, 20);
        if (bollinger != null) {
            result.setBollingerUpper(scale(bollinger.upper, 4));
            result.setBollingerMiddle(scale(bollinger.middle, 4));
            result.setBollingerLower(scale(bollinger.lower, 4));
        }
        BigDecimal momentum3 = returnPct(bars, 3);
        BigDecimal momentum6 = returnPct(bars, 6);
        BigDecimal volumeRatio = volumeRatio(bars);
        BigDecimal priceToVwap = percent(result.getCurrentPrice().subtract(vwap), vwap);
        BigDecimal openingHigh = bars.get(0).getHighPrice();
        BigDecimal openingLow = bars.get(0).getLowPrice();
        for (int i = 1; i < Math.min(3, bars.size()); i++) {
            openingHigh = openingHigh.max(bars.get(i).getHighPrice());
            openingLow = openingLow.min(bars.get(i).getLowPrice());
        }

        result.setVwap(scale(vwap, 4));
        LocalTime vwapEnableTime = config.getVwapEnableTime() == null ? LocalTime.of(9, 45) : config.getVwapEnableTime();
        BigDecimal sampleProgressPct = BigDecimal.valueOf(bars.size()).multiply(HUNDRED)
                .divide(BigDecimal.valueOf(totalIntradayBars(minutePeriod)), 2, RoundingMode.HALF_UP);
        BigDecimal minSampleProgressPct = config.getMinVolumeProgressPct() == null ? BigDecimal.ZERO : config.getMinVolumeProgressPct();
        boolean vwapTimeReady = !result.getLastBarTime().toLocalTime().isBefore(vwapEnableTime);
        boolean vwapSampleReady = sampleProgressPct.compareTo(minSampleProgressPct) >= 0;
        result.setVwapReady(vwapTimeReady && vwapSampleReady);
        if (!result.isVwapReady()) {
            result.getWarnings().add("早盘VWAP尚未稳定：需达到" + vwapEnableTime + "且完成样本进度不低于"
                    + minSampleProgressPct.setScale(2, RoundingMode.HALF_UP).toPlainString() + "%；当前优先用EMA和开盘区间确认");
        }
        result.setEma5(scale(ema5, 4));
        result.setEma10(scale(ema10, 4));
        result.setMomentum3Pct(scale(momentum3, 2));
        result.setMomentum6Pct(scale(momentum6, 2));
        result.setVolumeRatio(scale(volumeRatio, 2));
        result.setPriceToVwapPct(scale(priceToVwap, 2));
        result.setOpeningRangeHigh(scale(openingHigh, 4));
        result.setOpeningRangeLow(scale(openingLow, 4));
        result.setConsecutiveAboveVwap(consecutive(bars, vwap, true));
        result.setConsecutiveBelowVwap(consecutive(bars, vwap, false));
        result.setBullishTrend(ema5.compareTo(ema10) > 0 && result.getCurrentPrice().compareTo(ema5) >= 0);
        result.setBearishTrend(ema5.compareTo(ema10) < 0 && result.getCurrentPrice().compareTo(vwap) < 0);

        int availableWeight = 0;
        int weighted = 0;
        int raw = (result.getCurrentPrice().compareTo(vwap) >= 0 ? 12 : 3) + (vwap.compareTo(earlyVwap) >= 0 ? 8 : 1);
        if (result.isVwapReady()) {
            weighted += factor(result, "VWAP", "分时均价", raw, 20, config.getVwapWeight(), raw >= 16 ? "偏强" : raw >= 10 ? "中性" : "偏弱", "价格相对VWAP " + text(priceToVwap) + "%");
            availableWeight += value(config.getVwapWeight(), 20);
        } else {
            result.getFactors().add(new QuantIntradayFeatureVO.Factor("VWAP", "分时均价", 0, 0, "等待稳定", "达到策略配置的VWAP启用时间后参与评分"));
        }

        raw = (ema5.compareTo(ema10) > 0 ? 10 : 2) + (result.getCurrentPrice().compareTo(ema5) >= 0 ? 5 : 1);
        weighted += factor(result, "TREND", "短周期趋势", raw, 15, config.getTrendWeight(), raw >= 13 ? "多头" : raw >= 8 ? "整理" : "转弱", "EMA5与EMA10排列");
        availableWeight += value(config.getTrendWeight(), 15);

        raw = momentumScore(momentum3, 8) + momentumScore(momentum6, 7);
        weighted += factor(result, "MOMENTUM", "分钟动量", raw, 15, config.getMomentumWeight(), raw >= 12 ? "增强" : raw >= 7 ? "中性" : "减弱", "近3/6根涨跌 " + text(momentum3) + "% / " + text(momentum6) + "%");
        availableWeight += value(config.getMomentumWeight(), 15);

        raw = volumeRatio.compareTo(BigDecimal.ONE) >= 0 && volumeRatio.compareTo(new BigDecimal("2.5")) <= 0 ? 10 : volumeRatio.compareTo(new BigDecimal("0.7")) >= 0 ? 6 : 3;
        if (momentum3.signum() > 0 && volumeRatio.compareTo(BigDecimal.ONE) >= 0) raw += 5;
        raw = Math.min(raw, 15);
        weighted += factor(result, "VOLUME", "分钟量价", raw, 15, config.getVolumeWeight(), raw >= 12 ? "量价配合" : raw >= 7 ? "一般" : "量能不足", "最近一根对近5根均量比");
        availableWeight += value(config.getVolumeWeight(), 15);

        BigDecimal midpoint = openingLow.add(openingHigh).divide(new BigDecimal("2"), 8, RoundingMode.HALF_UP);
        raw = result.getCurrentPrice().compareTo(openingHigh) > 0 ? 10 : result.getCurrentPrice().compareTo(midpoint) >= 0 ? 6 : 2;
        weighted += factor(result, "OPENING_RANGE", "开盘区间", raw, 10, config.getOpeningRangeWeight(), raw >= 9 ? "突破" : raw >= 5 ? "区间上部" : "区间下部", "开盘前3根完成K线区间");
        availableWeight += value(config.getOpeningRangeWeight(), 10);

        List<MinuteKlineVO> benchmarkBars = benchmarkBars(benchmarkSource, result.getLastBarTime());
        RelativeStrength relativeStrength = relativeStrength(bars, benchmarkBars);
        if (relativeStrength == null) {
            result.getFactors().add(new QuantIntradayFeatureVO.Factor("RELATIVE_STRENGTH", "相对强弱", 0, 0, "基准缺失", "行业/风格基准分钟数据缺失时不作零分处罚"));
        } else {
            result.setBenchmarkSymbol(benchmarkSymbol);
            result.setBenchmarkName(benchmarkName);
            result.setBenchmarkReturnPct(scale(relativeStrength.benchmarkReturnPct, 2));
            result.setRelativeStrengthPct(scale(relativeStrength.relativePct, 2));
            raw = relativeStrength.relativePct.compareTo(new BigDecimal("1.5")) >= 0 ? 10
                    : relativeStrength.relativePct.compareTo(new BigDecimal("0.5")) >= 0 ? 8
                    : relativeStrength.relativePct.compareTo(new BigDecimal("-0.5")) >= 0 ? 5
                    : relativeStrength.relativePct.compareTo(new BigDecimal("-1.5")) >= 0 ? 3 : 1;
            weighted += factor(result, "RELATIVE_STRENGTH", "相对强弱", raw, 10, config.getRelativeStrengthWeight(),
                    raw >= 8 ? "强于基准" : raw >= 5 ? "接近基准" : "弱于基准",
                    "近" + relativeStrength.periodBars + "根涨跌 " + text(relativeStrength.securityReturnPct) + "% / 基准 "
                            + text(relativeStrength.benchmarkReturnPct) + "% / 超额 " + text(relativeStrength.relativePct) + "%（"
                            + (benchmarkName == null ? benchmarkSymbol : benchmarkName) + "）");
            availableWeight += value(config.getRelativeStrengthWeight(), 10);
        }

        BigDecimal maxDeviation = config.getMaxVwapDeviationPct() == null ? new BigDecimal("2.5") : config.getMaxVwapDeviationPct();
        raw = priceToVwap.abs().compareTo(maxDeviation) <= 0 ? 10 : priceToVwap.abs().compareTo(maxDeviation.multiply(new BigDecimal("2"))) <= 0 ? 6 : 2;
        raw += momentum3.compareTo(new BigDecimal("-2")) >= 0 && momentum3.compareTo(new BigDecimal("4")) <= 0 ? 5 : 1;
        raw = Math.min(raw, 15);
        weighted += factor(result, "RISK", "价格位置风险", raw, 15, config.getRiskWeight(), raw >= 12 ? "可控" : raw >= 7 ? "偏高" : "高", "偏离VWAP和短线涨跌幅");
        availableWeight += value(config.getRiskWeight(), 15);

        result.setScore(availableWeight == 0 ? 0 : Math.min(100, BigDecimal.valueOf(weighted).multiply(HUNDRED)
                .divide(BigDecimal.valueOf(availableWeight), 0, RoundingMode.HALF_UP).intValue()));
        result.setQualityStatus("VALID");
        result.setSufficient(true);
        return result;
    }

    private QuantIntradayFeatureVO insufficient(QuantIntradayFeatureVO result, String status, String warning) {
        result.setQualityStatus(status);
        result.getWarnings().add(warning);
        result.setScore(0);
        return result;
    }

    private int factor(QuantIntradayFeatureVO result, String code, String name, int raw, int rawMax, Integer configuredWeight, String status, String description) {
        int weight = value(configuredWeight, rawMax);
        int score = rawMax == 0 ? 0 : (int) Math.round((double) raw * weight / rawMax);
        result.getFactors().add(new QuantIntradayFeatureVO.Factor(code, name, score, weight, status, description));
        return score;
    }

    private List<MinuteKlineVO> validBars(List<MinuteKlineVO> source, QuantIntradayFeatureVO result) {
        List<MinuteKlineVO> bars = new ArrayList<>();
        if (source == null) return bars;
        source.stream().filter(this::valid).sorted(Comparator.comparing(MinuteKlineVO::getTime)).forEach(bar -> {
            if (!bars.isEmpty() && bars.get(bars.size() - 1).getTime().equals(bar.getTime())) {
                bars.set(bars.size() - 1, bar);
                if (!result.getWarnings().contains("分钟K存在重复时间，已保留最后一根")) result.getWarnings().add("分钟K存在重复时间，已保留最后一根");
            } else bars.add(bar);
        });
        return bars;
    }

    private boolean valid(MinuteKlineVO bar) {
        return bar != null && bar.getTime() != null && positive(bar.getOpenPrice()) && positive(bar.getHighPrice())
                && positive(bar.getLowPrice()) && positive(bar.getClosePrice()) && bar.getHighPrice().compareTo(bar.getLowPrice()) >= 0
                && bar.getHighPrice().compareTo(bar.getOpenPrice()) >= 0 && bar.getHighPrice().compareTo(bar.getClosePrice()) >= 0
                && bar.getLowPrice().compareTo(bar.getOpenPrice()) <= 0 && bar.getLowPrice().compareTo(bar.getClosePrice()) <= 0;
    }

    private boolean hasUnexpectedGap(List<MinuteKlineVO> bars, int period) {
        for (int i = 1; i < bars.size(); i++) {
            long minutes = Duration.between(bars.get(i - 1).getTime(), bars.get(i).getTime()).toMinutes();
            if (minutes <= period * 2L) continue;
            LocalTime left = bars.get(i - 1).getTime().toLocalTime();
            LocalTime right = bars.get(i).getTime().toLocalTime();
            if (!(!left.isBefore(LocalTime.of(11, 25)) && !right.isAfter(LocalTime.of(13, 5)))) return true;
        }
        return false;
    }

    private BigDecimal vwap(List<MinuteKlineVO> bars, int size) {
        BigDecimal amount = BigDecimal.ZERO, volume = BigDecimal.ZERO;
        for (int i = 0; i < size; i++) {
            MinuteKlineVO bar = bars.get(i);
            if (bar.getAmount() != null && bar.getVolume() != null && bar.getVolume() > 0) {
                amount = amount.add(bar.getAmount()); volume = volume.add(BigDecimal.valueOf(bar.getVolume()));
            }
        }
        if (volume.signum() > 0 && amount.signum() > 0) return amount.divide(volume, 8, RoundingMode.HALF_UP);
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = 0; i < size; i++) sum = sum.add(bars.get(i).getClosePrice());
        return sum.divide(BigDecimal.valueOf(size), 8, RoundingMode.HALF_UP);
    }

    private BigDecimal ema(List<MinuteKlineVO> bars, int period) {
        BigDecimal alpha = new BigDecimal("2").divide(BigDecimal.valueOf(period + 1L), 12, RoundingMode.HALF_UP);
        BigDecimal value = bars.get(0).getClosePrice();
        for (int i = 1; i < bars.size(); i++) value = bars.get(i).getClosePrice().multiply(alpha).add(value.multiply(BigDecimal.ONE.subtract(alpha)));
        return value;
    }

    private MacdValues macd(List<MinuteKlineVO> bars) {
        if (bars.size() < 26) return null;
        BigDecimal alpha12 = new BigDecimal("2").divide(new BigDecimal("13"), 12, RoundingMode.HALF_UP);
        BigDecimal alpha26 = new BigDecimal("2").divide(new BigDecimal("27"), 12, RoundingMode.HALF_UP);
        BigDecimal alpha9 = new BigDecimal("2").divide(new BigDecimal("10"), 12, RoundingMode.HALF_UP);
        BigDecimal ema12 = bars.get(0).getClosePrice();
        BigDecimal ema26 = ema12;
        BigDecimal signal = BigDecimal.ZERO;
        BigDecimal value = BigDecimal.ZERO;
        for (int i = 1; i < bars.size(); i++) {
            BigDecimal close = bars.get(i).getClosePrice();
            ema12 = close.multiply(alpha12).add(ema12.multiply(BigDecimal.ONE.subtract(alpha12)));
            ema26 = close.multiply(alpha26).add(ema26.multiply(BigDecimal.ONE.subtract(alpha26)));
            value = ema12.subtract(ema26);
            signal = i == 1 ? value : value.multiply(alpha9).add(signal.multiply(BigDecimal.ONE.subtract(alpha9)));
        }
        return new MacdValues(value, signal, value.subtract(signal));
    }

    private KdjValues kdj(List<MinuteKlineVO> bars, int period) {
        if (bars.size() < period) return null;
        BigDecimal k = new BigDecimal("50");
        BigDecimal d = new BigDecimal("50");
        for (int i = period - 1; i < bars.size(); i++) {
            BigDecimal high = bars.get(i).getHighPrice();
            BigDecimal low = bars.get(i).getLowPrice();
            for (int j = i - period + 1; j <= i; j++) {
                high = high.max(bars.get(j).getHighPrice());
                low = low.min(bars.get(j).getLowPrice());
            }
            BigDecimal range = high.subtract(low);
            BigDecimal rsv = range.signum() == 0 ? new BigDecimal("50")
                    : bars.get(i).getClosePrice().subtract(low).multiply(HUNDRED)
                    .divide(range, 8, RoundingMode.HALF_UP);
            k = k.multiply(new BigDecimal("2")).add(rsv).divide(new BigDecimal("3"), 8, RoundingMode.HALF_UP);
            d = d.multiply(new BigDecimal("2")).add(k).divide(new BigDecimal("3"), 8, RoundingMode.HALF_UP);
        }
        return new KdjValues(k, d, k.multiply(new BigDecimal("3")).subtract(d.multiply(new BigDecimal("2"))));
    }

    private BollingerValues bollinger(List<MinuteKlineVO> bars, int period) {
        if (bars.size() < period) return null;
        int start = bars.size() - period;
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = start; i < bars.size(); i++) sum = sum.add(bars.get(i).getClosePrice());
        BigDecimal middle = sum.divide(BigDecimal.valueOf(period), 8, RoundingMode.HALF_UP);
        BigDecimal variance = BigDecimal.ZERO;
        for (int i = start; i < bars.size(); i++) {
            BigDecimal delta = bars.get(i).getClosePrice().subtract(middle);
            variance = variance.add(delta.multiply(delta));
        }
        BigDecimal deviation = BigDecimal.valueOf(Math.sqrt(variance
                .divide(BigDecimal.valueOf(period), 12, RoundingMode.HALF_UP).doubleValue()));
        return new BollingerValues(middle.add(deviation.multiply(new BigDecimal("2"))), middle,
                middle.subtract(deviation.multiply(new BigDecimal("2"))));
    }

    private BigDecimal returnPct(List<MinuteKlineVO> bars, int period) {
        BigDecimal base = bars.get(Math.max(0, bars.size() - period - 1)).getClosePrice();
        return percent(bars.get(bars.size() - 1).getClosePrice().subtract(base), base);
    }

    private BigDecimal volumeRatio(List<MinuteKlineVO> bars) {
        long latest = bars.get(bars.size() - 1).getVolume() == null ? 0L : bars.get(bars.size() - 1).getVolume();
        long sum = 0; int count = 0;
        for (int i = Math.max(0, bars.size() - 6); i < bars.size() - 1; i++) if (bars.get(i).getVolume() != null && bars.get(i).getVolume() > 0) { sum += bars.get(i).getVolume(); count++; }
        return latest <= 0 || sum <= 0 || count == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(latest).multiply(BigDecimal.valueOf(count)).divide(BigDecimal.valueOf(sum), 8, RoundingMode.HALF_UP);
    }

    private int consecutive(List<MinuteKlineVO> bars, BigDecimal threshold, boolean above) {
        int count = 0;
        for (int i = bars.size() - 1; i >= 0; i--) {
            int compared = bars.get(i).getClosePrice().compareTo(threshold);
            if ((above && compared >= 0) || (!above && compared < 0)) count++; else break;
        }
        return count;
    }

    private List<MinuteKlineVO> benchmarkBars(List<MinuteKlineVO> source, java.time.LocalDateTime lastBarTime) {
        List<MinuteKlineVO> bars = new ArrayList<>();
        if (source == null || lastBarTime == null) return bars;
        source.stream().filter(this::valid).filter(bar -> !bar.getTime().isAfter(lastBarTime))
                .sorted(Comparator.comparing(MinuteKlineVO::getTime)).forEach(bars::add);
        return bars;
    }

    private RelativeStrength relativeStrength(List<MinuteKlineVO> bars, List<MinuteKlineVO> benchmarkBars) {
        int periodBars = Math.min(6, Math.min(bars.size(), benchmarkBars.size()) - 1);
        if (periodBars < 3) return null;
        BigDecimal securityReturn = returnPct(bars, periodBars);
        BigDecimal benchmarkReturn = returnPct(benchmarkBars, periodBars);
        RelativeStrength result = new RelativeStrength();
        result.periodBars = periodBars;
        result.securityReturnPct = securityReturn;
        result.benchmarkReturnPct = benchmarkReturn;
        result.relativePct = securityReturn.subtract(benchmarkReturn);
        return result;
    }

    private static class RelativeStrength {
        private int periodBars;
        private BigDecimal securityReturnPct;
        private BigDecimal benchmarkReturnPct;
        private BigDecimal relativePct;
    }

    private static class MacdValues {
        private final BigDecimal value;
        private final BigDecimal signal;
        private final BigDecimal histogram;

        private MacdValues(BigDecimal value, BigDecimal signal, BigDecimal histogram) {
            this.value = value;
            this.signal = signal;
            this.histogram = histogram;
        }
    }

    private static class KdjValues {
        private final BigDecimal k;
        private final BigDecimal d;
        private final BigDecimal j;

        private KdjValues(BigDecimal k, BigDecimal d, BigDecimal j) {
            this.k = k;
            this.d = d;
            this.j = j;
        }
    }

    private static class BollingerValues {
        private final BigDecimal upper;
        private final BigDecimal middle;
        private final BigDecimal lower;

        private BollingerValues(BigDecimal upper, BigDecimal middle, BigDecimal lower) {
            this.upper = upper;
            this.middle = middle;
            this.lower = lower;
        }
    }

    private int momentumScore(BigDecimal value, int max) {
        if (value.signum() > 0 && value.compareTo(new BigDecimal("3")) <= 0) return max;
        if (value.signum() > 0 && value.compareTo(new BigDecimal("6")) <= 0) return Math.max(1, max - 3);
        return value.compareTo(new BigDecimal("-1")) >= 0 ? Math.max(1, max / 2) : 1;
    }

    private BigDecimal percent(BigDecimal change, BigDecimal base) { return base.signum() == 0 ? BigDecimal.ZERO : change.multiply(HUNDRED).divide(base, 8, RoundingMode.HALF_UP); }
    private int value(Integer value, int fallback) { return value == null ? fallback : Math.max(0, value); }
    private int period(QuantIntradayStrategyConfigEntity config) { try { return Math.max(1, Integer.parseInt(config.getMainPeriod())); } catch (Exception ignored) { return 5; } }
    private int totalIntradayBars(int periodMinutes) { return Math.max(1, 240 / Math.max(1, periodMinutes)); }
    private boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
    private BigDecimal scale(BigDecimal value, int scale) { return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP); }
    private String text(BigDecimal value) { return value == null ? "--" : value.setScale(2, RoundingMode.HALF_UP).toPlainString(); }
}
