package net.lab1024.sa.admin.module.business.quant.decision.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds continuous research signals without changing the production score. */
class QuantTechnicalChallengerSignalEngine {

    static final String TREND_DISTANCE = "TREND_DISTANCE";
    static final String MEAN_REVERSION_20 = "MEAN_REVERSION_20";
    static final String VOLUME_CONFIRMATION = "VOLUME_CONFIRMATION";
    static final String LOW_VOLATILITY = "LOW_VOLATILITY";
    static final String DRAWDOWN_RESILIENCE = "DRAWDOWN_RESILIENCE";
    static final String SHORT_REVERSAL_5 = "SHORT_REVERSAL_5";
    static final String RISK_ADJUSTED_REVERSAL_20 = "RISK_ADJUSTED_REVERSAL_20";
    static final String UPTREND_PULLBACK = "UPTREND_PULLBACK";
    static final String LOW_VOL_REVERSAL_20 = "LOW_VOL_REVERSAL_20";
    static final String UPTREND_SHORT_PULLBACK = "UPTREND_SHORT_PULLBACK";
    static final String SMOOTHED_LOW_VOL_REVERSAL_20 = "SMOOTHED_LOW_VOL_REVERSAL_20";
    static final String QUALITY_REVERSAL_20 = "QUALITY_REVERSAL_20";
    static final String SMOOTHED_QUALITY_REVERSAL_20 = "SMOOTHED_QUALITY_REVERSAL_20";
    static final String INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20 = "INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20";
    static final String INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20 = "INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20";
    static final String INDUSTRY_NEUTRAL_QUALITY_CONSENSUS_20 = "INDUSTRY_NEUTRAL_QUALITY_CONSENSUS_20";
    static final String INDUSTRY_NEUTRAL_QUALITY_STRONG_20 = "INDUSTRY_NEUTRAL_QUALITY_STRONG_20";
    static final String BOUNDED_QUALITY_REVERSAL_20 = "BOUNDED_QUALITY_REVERSAL_20";
    static final String INDUSTRY_NEUTRAL_BOUNDED_QUALITY_20 = "INDUSTRY_NEUTRAL_BOUNDED_QUALITY_20";
    static final String INDUSTRY_NEUTRAL_BOUNDED_QUALITY_STRONG_20 =
            "INDUSTRY_NEUTRAL_BOUNDED_QUALITY_STRONG_20";
    static final String QUALITY_STRENGTH_70_20 = "QUALITY_STRENGTH_70_20";
    static final String MARKET_REGIME_ADAPTIVE_QUALITY_20 = "MARKET_REGIME_ADAPTIVE_QUALITY_20";
    static final String QUALITY_RESILIENCE_GATE_20 = "QUALITY_RESILIENCE_GATE_20";
    static final String INDUSTRY_NEUTRAL_RISK_COMPONENT = "INDUSTRY_NEUTRAL_RISK_COMPONENT";
    static final String INDUSTRY_NEUTRAL_FUNDAMENTAL_COMPONENT = "INDUSTRY_NEUTRAL_FUNDAMENTAL_COMPONENT";
    static final String INDUSTRY_NEUTRAL_DEFENSIVE_QUALITY = "INDUSTRY_NEUTRAL_DEFENSIVE_QUALITY";
    static final String INDUSTRY_NEUTRAL_DEFENSIVE_CONSENSUS = "INDUSTRY_NEUTRAL_DEFENSIVE_CONSENSUS";
    static final String REVERSAL_CORE_BALANCED_20 = "REVERSAL_CORE_BALANCED_20";
    static final String REVERSAL_CORE_CONSENSUS_20 = "REVERSAL_CORE_CONSENSUS_20";
    private static final BigDecimal CURRENT_SCORE_WEIGHT = new BigDecimal("0.35");
    private static final BigDecimal PREVIOUS_SCORE_WEIGHT = BigDecimal.ONE.subtract(CURRENT_SCORE_WEIGHT);
    private static final List<String> BASE_CODES = Collections.unmodifiableList(Arrays.asList(
            TREND_DISTANCE,
            MEAN_REVERSION_20,
            VOLUME_CONFIRMATION,
            LOW_VOLATILITY,
            DRAWDOWN_RESILIENCE,
            SHORT_REVERSAL_5,
            RISK_ADJUSTED_REVERSAL_20,
            UPTREND_PULLBACK,
            LOW_VOL_REVERSAL_20,
            UPTREND_SHORT_PULLBACK,
            BOUNDED_QUALITY_REVERSAL_20));
    private static final List<String> CODES = Collections.unmodifiableList(Arrays.asList(
            TREND_DISTANCE,
            MEAN_REVERSION_20,
            VOLUME_CONFIRMATION,
            LOW_VOLATILITY,
            DRAWDOWN_RESILIENCE,
            SHORT_REVERSAL_5,
            RISK_ADJUSTED_REVERSAL_20,
            UPTREND_PULLBACK,
            LOW_VOL_REVERSAL_20,
            UPTREND_SHORT_PULLBACK,
            SMOOTHED_LOW_VOL_REVERSAL_20,
            QUALITY_REVERSAL_20,
            SMOOTHED_QUALITY_REVERSAL_20,
            INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20,
            INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20,
            INDUSTRY_NEUTRAL_QUALITY_CONSENSUS_20,
            INDUSTRY_NEUTRAL_QUALITY_STRONG_20,
            BOUNDED_QUALITY_REVERSAL_20,
            INDUSTRY_NEUTRAL_BOUNDED_QUALITY_20,
            INDUSTRY_NEUTRAL_BOUNDED_QUALITY_STRONG_20,
            QUALITY_STRENGTH_70_20,
            MARKET_REGIME_ADAPTIVE_QUALITY_20,
            QUALITY_RESILIENCE_GATE_20,
            INDUSTRY_NEUTRAL_DEFENSIVE_QUALITY,
            INDUSTRY_NEUTRAL_DEFENSIVE_CONSENSUS,
            REVERSAL_CORE_BALANCED_20,
            REVERSAL_CORE_CONSENSUS_20));

    static List<String> codes() {
        return CODES;
    }

    static List<String> baseCodes() {
        return BASE_CODES;
    }

    Map<String, BigDecimal> signals(QuantDecisionEngine.Metrics metrics) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        if (metrics == null || !metrics.isSufficient()) return result;

        BigDecimal closeToMa20 = relative(metrics.getClose(), metrics.getMa20());
        BigDecimal ma20ToMa60 = relative(metrics.getMa20(), metrics.getMa60());
        BigDecimal atrPct = ratio(metrics.getAtr14(), metrics.getClose());
        BigDecimal return5 = metrics.getReturn5();
        BigDecimal return20 = metrics.getReturn20();
        BigDecimal volumeRatio = metrics.getVolumeRatio();
        BigDecimal drawdown20 = metrics.getDrawdown20();

        put(result, TREND_DISTANCE, add(closeToMa20, ma20ToMa60));
        put(result, MEAN_REVERSION_20, return20 == null ? null : return20.negate());
        put(result, VOLUME_CONFIRMATION,
                return20 == null || volumeRatio == null ? null : return20.multiply(bounded(volumeRatio, "0.50", "2.00")));
        put(result, LOW_VOLATILITY, atrPct == null ? null : atrPct.negate());
        put(result, DRAWDOWN_RESILIENCE, drawdown20);
        put(result, SHORT_REVERSAL_5, return5 == null ? null : return5.negate());
        put(result, RISK_ADJUSTED_REVERSAL_20,
                return20 == null || atrPct == null || atrPct.signum() <= 0
                        ? null : return20.negate().divide(atrPct, 12, RoundingMode.HALF_UP));
        put(result, UPTREND_PULLBACK, uptrendPullback(closeToMa20, ma20ToMa60));
        put(result, LOW_VOL_REVERSAL_20,
                return20 == null || atrPct == null ? null
                        : return20.negate().subtract(atrPct.multiply(new BigDecimal("2.00"))));
        put(result, UPTREND_SHORT_PULLBACK,
                uptrendShortPullback(return5, closeToMa20, ma20ToMa60));
        put(result, BOUNDED_QUALITY_REVERSAL_20,
                boundedQualityReversal(return20, atrPct, drawdown20));
        return result;
    }

    /** Adds causal cross-sectional composites and persistent scores using only current and prior dates. */
    void decorateDerivedScores(Map<String, Integer> scores, Map<String, BigDecimal> persistentState) {
        if (scores == null || persistentState == null) return;
        Integer lowVolReversal = scores.get(LOW_VOL_REVERSAL_20);
        putSmoothedScore(scores, persistentState, SMOOTHED_LOW_VOL_REVERSAL_20, lowVolReversal);

        Integer meanReversion = scores.get(MEAN_REVERSION_20);
        if (meanReversion != null && lowVolReversal != null) {
            int balanced = BigDecimal.valueOf(meanReversion).add(BigDecimal.valueOf(lowVolReversal))
                    .divide(new BigDecimal("2"), 0, RoundingMode.HALF_UP).intValue();
            scores.put(REVERSAL_CORE_BALANCED_20, balanced);
            scores.put(REVERSAL_CORE_CONSENSUS_20, Math.min(meanReversion, lowVolReversal));
        }
        Integer lowVolatility = scores.get(LOW_VOLATILITY);
        Integer resilience = scores.get(DRAWDOWN_RESILIENCE);
        if (meanReversion != null && lowVolatility != null && resilience != null) {
            int qualityReversal = BigDecimal.valueOf(meanReversion).multiply(new BigDecimal("0.55"))
                    .add(BigDecimal.valueOf(lowVolatility).multiply(new BigDecimal("0.30")))
                    .add(BigDecimal.valueOf(resilience).multiply(new BigDecimal("0.15")))
                    .setScale(0, RoundingMode.HALF_UP).intValue();
            scores.put(QUALITY_REVERSAL_20, qualityReversal);
            putSmoothedScore(scores, persistentState, SMOOTHED_QUALITY_REVERSAL_20, qualityReversal);
        }

        Integer industryLowVol = scores.get(INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20);
        Integer industryQuality = scores.get(INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20);
        if (industryLowVol != null && industryQuality != null) {
            int consensus = Math.min(industryLowVol, industryQuality);
            // Require both industry-neutral components to clear the cross-sectional median.
            // Weak consensus scores are shifted below zero so they cannot occupy the head portfolio.
            scores.put(INDUSTRY_NEUTRAL_QUALITY_CONSENSUS_20, consensus >= 50 ? consensus : consensus - 50);
            // The strong variant requires a materially positive industry signal from both components.
            // Keeping weak names in the candidate universe (with negative scores) preserves coverage
            // accounting while preventing marginal consensus from filling the top-ranked portfolio.
            scores.put(INDUSTRY_NEUTRAL_QUALITY_STRONG_20, consensus >= 60 ? consensus : consensus - 60);

            Integer industryBounded = scores.get(INDUSTRY_NEUTRAL_BOUNDED_QUALITY_20);
            if (industryBounded != null) {
                int boundedConsensus = Math.min(industryBounded, consensus);
                // Require both bounded reversal and quality consensus to clear a hard strength floor.
                scores.put(INDUSTRY_NEUTRAL_BOUNDED_QUALITY_STRONG_20,
                        boundedConsensus >= 60 ? boundedConsensus : boundedConsensus - 60);
            }
            // Keep weak consensus names in coverage accounting, but prevent them from
            // filling the head portfolio when the common signal is below a hard floor.
            scores.put(QUALITY_STRENGTH_70_20, consensus >= 70 ? consensus : consensus - 70);
            // The validation layer applies the market-regime blend using this complete
            // score, so the candidate remains causally generated and fully auditable.
            scores.put(MARKET_REGIME_ADAPTIVE_QUALITY_20, consensus);

            // Keep a separate head-portfolio risk challenger: quality consensus must
            // agree with drawdown resilience before a signal can enter the positive
            // ranking region. Weak resilience remains visible for coverage auditing.
            Integer drawdownResilience = scores.get(DRAWDOWN_RESILIENCE);
            if (drawdownResilience != null) {
                int resilientConsensus = Math.min(consensus, drawdownResilience);
                scores.put(QUALITY_RESILIENCE_GATE_20,
                        resilientConsensus >= 60 ? resilientConsensus : resilientConsensus - 60);
            }
        }

        Integer riskQuality = scores.get(INDUSTRY_NEUTRAL_RISK_COMPONENT);
        Integer fundamentalQuality = scores.get(INDUSTRY_NEUTRAL_FUNDAMENTAL_COMPONENT);
        if (riskQuality != null && fundamentalQuality != null) {
            int defensiveQuality = BigDecimal.valueOf(riskQuality).multiply(new BigDecimal("0.60"))
                    .add(BigDecimal.valueOf(fundamentalQuality).multiply(new BigDecimal("0.40")))
                    .setScale(0, RoundingMode.HALF_UP).intValue();
            scores.put(INDUSTRY_NEUTRAL_DEFENSIVE_QUALITY, defensiveQuality);
            scores.put(INDUSTRY_NEUTRAL_DEFENSIVE_CONSENSUS,
                    Math.min(riskQuality, fundamentalQuality));
        }
    }

    BigDecimal qualitySignal(Map<String, BigDecimal> signals) {
        if (signals == null) return null;
        BigDecimal meanReversion = signals.get(MEAN_REVERSION_20);
        BigDecimal lowVolatility = signals.get(LOW_VOLATILITY);
        BigDecimal resilience = signals.get(DRAWDOWN_RESILIENCE);
        if (meanReversion == null || lowVolatility == null || resilience == null) return null;
        return meanReversion.multiply(new BigDecimal("0.55"))
                .add(lowVolatility.multiply(new BigDecimal("0.30")))
                .add(resilience.multiply(new BigDecimal("0.15")));
    }

    static String name(String code) {
        if (TREND_DISTANCE.equals(code)) return "连续趋势距离";
        if (MEAN_REVERSION_20.equals(code)) return "20日均值回归";
        if (VOLUME_CONFIRMATION.equals(code)) return "连续量价确认";
        if (LOW_VOLATILITY.equals(code)) return "低波动";
        if (DRAWDOWN_RESILIENCE.equals(code)) return "回撤韧性";
        if (SHORT_REVERSAL_5.equals(code)) return "5日短期反转";
        if (RISK_ADJUSTED_REVERSAL_20.equals(code)) return "波动调整20日反转";
        if (UPTREND_PULLBACK.equals(code)) return "上升趋势回踩";
        if (LOW_VOL_REVERSAL_20.equals(code)) return "低波动20日回归";
        if (UPTREND_SHORT_PULLBACK.equals(code)) return "上升趋势短回踩";
        if (SMOOTHED_LOW_VOL_REVERSAL_20.equals(code)) return "平滑低波动20日回归";
        if (QUALITY_REVERSAL_20.equals(code)) return "低波动质量回归";
        if (SMOOTHED_QUALITY_REVERSAL_20.equals(code)) return "平滑低波动质量回归";
        if (INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20.equals(code)) return "行业中性低波动20日回归";
        if (INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20.equals(code)) return "行业中性低波动质量回归";
        if (INDUSTRY_NEUTRAL_QUALITY_CONSENSUS_20.equals(code)) return "行业中性质量共识回归";
        if (INDUSTRY_NEUTRAL_QUALITY_STRONG_20.equals(code)) return "行业中性质量强信号回归";
        if (BOUNDED_QUALITY_REVERSAL_20.equals(code)) return "有界质量回归20日";
        if (INDUSTRY_NEUTRAL_BOUNDED_QUALITY_20.equals(code)) return "行业中性有界质量回归20日";
        if (INDUSTRY_NEUTRAL_BOUNDED_QUALITY_STRONG_20.equals(code)) return "行业中性有界质量强信号回归";
        if (QUALITY_STRENGTH_70_20.equals(code)) return "质量共识70分强度门槛";
        if (MARKET_REGIME_ADAPTIVE_QUALITY_20.equals(code)) return "市场状态自适应质量回归";
        if (QUALITY_RESILIENCE_GATE_20.equals(code)) return "质量韧性60分门槛回归";
        if (INDUSTRY_NEUTRAL_DEFENSIVE_QUALITY.equals(code)) return "行业中性防御质量组合";
        if (INDUSTRY_NEUTRAL_DEFENSIVE_CONSENSUS.equals(code)) return "行业中性防御质量共识";
        if (REVERSAL_CORE_BALANCED_20.equals(code)) return "20日回归稳健等权组合";
        if (REVERSAL_CORE_CONSENSUS_20.equals(code)) return "20日回归保守共识";
        return code;
    }

    private void putSmoothedScore(Map<String, Integer> scores, Map<String, BigDecimal> persistentState,
                                  String code, Integer currentScore) {
        if (currentScore == null) return;
        BigDecimal current = BigDecimal.valueOf(currentScore);
        BigDecimal previous = persistentState.get(code);
        BigDecimal smoothed = previous == null ? current
                : current.multiply(CURRENT_SCORE_WEIGHT).add(previous.multiply(PREVIOUS_SCORE_WEIGHT));
        persistentState.put(code, smoothed);
        scores.put(code, smoothed.setScale(0, RoundingMode.HALF_UP).intValue());
    }

    private BigDecimal uptrendPullback(BigDecimal closeToMa20, BigDecimal ma20ToMa60) {
        if (closeToMa20 == null || ma20ToMa60 == null) return null;
        if (ma20ToMa60.signum() <= 0) {
            return BigDecimal.ONE.negate().add(ma20ToMa60).subtract(closeToMa20.abs());
        }
        return ma20ToMa60.subtract(closeToMa20.abs());
    }

    private BigDecimal uptrendShortPullback(BigDecimal return5, BigDecimal closeToMa20,
                                             BigDecimal ma20ToMa60) {
        if (return5 == null || closeToMa20 == null || ma20ToMa60 == null) return null;
        if (ma20ToMa60.signum() <= 0) {
            return BigDecimal.ONE.negate().add(ma20ToMa60)
                    .subtract(closeToMa20.abs()).add(return5.negate());
        }
        return ma20ToMa60.add(return5.negate())
                .subtract(closeToMa20.abs().multiply(new BigDecimal("0.50")));
    }

    /** Caps extreme losers before combining quality evidence so distressed names do not dominate reversal ranks. */
    private BigDecimal boundedQualityReversal(BigDecimal return20, BigDecimal atrPct, BigDecimal drawdown20) {
        if (return20 == null || atrPct == null || drawdown20 == null) return null;
        BigDecimal boundedReversal = bounded(return20.negate(), "-0.08", "0.08");
        BigDecimal boundedVolatility = bounded(atrPct.negate(), "-0.05", "0.00");
        BigDecimal boundedResilience = bounded(drawdown20, "-0.20", "0.00");
        return boundedReversal.multiply(new BigDecimal("0.50"))
                .add(boundedVolatility.multiply(new BigDecimal("0.25")))
                .add(boundedResilience.multiply(new BigDecimal("0.25")));
    }

    private void put(Map<String, BigDecimal> target, String code, BigDecimal value) {
        if (value != null) target.put(code, value.setScale(10, RoundingMode.HALF_UP));
    }

    private BigDecimal relative(BigDecimal value, BigDecimal base) {
        BigDecimal ratio = ratio(value, base);
        return ratio == null ? null : ratio.subtract(BigDecimal.ONE);
    }

    private BigDecimal ratio(BigDecimal value, BigDecimal base) {
        if (value == null || base == null || base.signum() == 0) return null;
        return value.divide(base, 12, RoundingMode.HALF_UP);
    }

    private BigDecimal add(BigDecimal left, BigDecimal right) {
        return left == null || right == null ? null : left.add(right);
    }

    private BigDecimal bounded(BigDecimal value, String minimum, String maximum) {
        return value.max(new BigDecimal(minimum)).min(new BigDecimal(maximum));
    }
}
