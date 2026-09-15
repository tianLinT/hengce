package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayFeatureVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantIntradayFeatureEngineTest {

    private final QuantIntradayFeatureEngine engine = new QuantIntradayFeatureEngine();

    @Test
    void bullishFiveMinuteBarsShouldProduceExplainableFeatureScore() {
        List<MinuteKlineVO> bars = barsAt(LocalTime.of(9, 35), 8, 5, new BigDecimal("10.00"), new BigDecimal("0.05"));

        QuantIntradayFeatureVO result = engine.evaluate(bars, config());

        assertTrue(result.isSufficient());
        assertEquals("VALID", result.getQualityStatus());
        assertTrue(result.isBullishTrend());
        assertTrue(result.getScore() > 0);
        assertNotNull(result.getVwap());
        assertEquals(7, result.getFactors().size());
    }

    @Test
    void lunchBreakGapShouldBeTreatedAsNormalSessionBoundary() {
        List<MinuteKlineVO> bars = Arrays.asList(
                bar(LocalTime.of(11, 15), "10.00"), bar(LocalTime.of(11, 20), "10.02"),
                bar(LocalTime.of(11, 25), "10.04"), bar(LocalTime.of(11, 30), "10.06"),
                bar(LocalTime.of(13, 5), "10.08"), bar(LocalTime.of(13, 10), "10.10"));

        QuantIntradayFeatureVO result = engine.evaluate(bars, config());

        assertTrue(result.isSufficient());
        assertEquals("VALID", result.getQualityStatus());
    }

    @Test
    void unexpectedGapShouldRejectFeatureCalculation() {
        List<MinuteKlineVO> bars = Arrays.asList(
                bar(LocalTime.of(9, 35), "10.00"), bar(LocalTime.of(9, 40), "10.02"),
                bar(LocalTime.of(9, 45), "10.04"), bar(LocalTime.of(10, 10), "10.06"),
                bar(LocalTime.of(10, 15), "10.08"), bar(LocalTime.of(10, 20), "10.10"));

        QuantIntradayFeatureVO result = engine.evaluate(bars, config());

        assertFalse(result.isSufficient());
        assertEquals("MISSING_BARS", result.getQualityStatus());
    }

    @Test
    void fewerThanSixBarsShouldBeInsufficient() {
        QuantIntradayFeatureVO result = engine.evaluate(
                barsAt(LocalTime.of(9, 35), 5, 5, new BigDecimal("10.00"), new BigDecimal("0.02")), config());

        assertFalse(result.isSufficient());
        assertEquals("INSUFFICIENT_BARS", result.getQualityStatus());
    }

    @Test
    void longSeriesShouldExposeReadOnlyTechnicalIndicators() {
        QuantIntradayFeatureVO result = engine.evaluate(
                barsAt(LocalTime.of(9, 35), 35, 5, new BigDecimal("10.00"), new BigDecimal("0.02")), config());

        assertTrue(result.isSufficient());
        assertNotNull(result.getMacd());
        assertNotNull(result.getMacdSignal());
        assertNotNull(result.getMacdHistogram());
        assertNotNull(result.getKdjK());
        assertNotNull(result.getKdjD());
        assertNotNull(result.getKdjJ());
        assertNotNull(result.getBollingerUpper());
        assertNotNull(result.getBollingerMiddle());
        assertNotNull(result.getBollingerLower());
        assertTrue(result.getBollingerUpper().compareTo(result.getBollingerMiddle()) >= 0);
        assertTrue(result.getBollingerMiddle().compareTo(result.getBollingerLower()) >= 0);
    }

    private QuantIntradayStrategyConfigEntity config() {
        QuantIntradayStrategyConfigEntity config = new QuantIntradayStrategyConfigEntity();
        config.setMainPeriod("5");
        config.setConfirmBars(2);
        config.setVwapWeight(20);
        config.setTrendWeight(15);
        config.setMomentumWeight(15);
        config.setVolumeWeight(15);
        config.setOpeningRangeWeight(10);
        config.setRiskWeight(15);
        config.setMaxVwapDeviationPct(new BigDecimal("2.5"));
        return config;
    }

    private List<MinuteKlineVO> barsAt(LocalTime start, int count, int stepMinutes, BigDecimal base, BigDecimal increment) {
        List<MinuteKlineVO> bars = new ArrayList<>();
        for (int i = 0; i < count; i++) bars.add(bar(start.plusMinutes((long) i * stepMinutes), base.add(increment.multiply(BigDecimal.valueOf(i))).toPlainString()));
        return bars;
    }

    private MinuteKlineVO bar(LocalTime time, String closeText) {
        BigDecimal close = new BigDecimal(closeText);
        MinuteKlineVO bar = new MinuteKlineVO();
        bar.setTime(LocalDateTime.of(LocalDate.of(2026, 7, 31), time));
        bar.setOpenPrice(close.subtract(new BigDecimal("0.01")));
        bar.setHighPrice(close.add(new BigDecimal("0.02")));
        bar.setLowPrice(close.subtract(new BigDecimal("0.02")));
        bar.setClosePrice(close);
        bar.setVolume(1000L);
        bar.setAmount(close.multiply(BigDecimal.valueOf(1000L)));
        return bar;
    }
}
