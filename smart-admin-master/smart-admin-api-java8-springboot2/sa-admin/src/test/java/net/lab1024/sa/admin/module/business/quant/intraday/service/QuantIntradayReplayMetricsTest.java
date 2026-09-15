package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QuantIntradayReplayMetricsTest {

    @Test
    void calculatesPathRiskAndNetReturnFromRawEntry() {
        MinuteKlineVO first = bar("10.00", "10.40", "9.50", "10.20");
        MinuteKlineVO second = bar("10.20", "11.00", "9.80", "10.80");
        MinuteKlineVO third = bar("10.80", "11.20", "10.50", "11.00");

        QuantIntradayReplayMetrics.Result result = QuantIntradayReplayMetrics.calculate(
                Arrays.asList(first, second, third), 1,
                new BigDecimal("10.00"), new BigDecimal("10.05"), new BigDecimal("11.00"), 1, 0);

        assertEquals(new BigDecimal("10.0000"), result.getGrossReturnPct());
        assertEquals(new BigDecimal("0.5000"), result.getSlippageCostPct());
        assertEquals(new BigDecimal("-2.4876"), result.getMaePct());
        assertEquals(new BigDecimal("11.4428"), result.getMfePct());
        assertEquals(new BigDecimal("9.4227"), result.getNetReturnPct());
    }

    @Test
    void compoundsDailyReturnsAndTracksPeakDrawdown() {
        List<BigDecimal> daily = Arrays.asList(new BigDecimal("10"), new BigDecimal("-20"), new BigDecimal("5"));

        assertEquals(new BigDecimal("-7.6000"), QuantIntradayReplayMetrics.compoundedReturnPct(daily));
        assertEquals(new BigDecimal("-20.0000"), QuantIntradayReplayMetrics.maxDrawdownPct(daily));
    }

    @Test
    void usesConfiguredAccountRatesWhenProvided() {
        MinuteKlineVO first = bar("10.00", "10.40", "9.50", "10.20");
        QuantIntradayReplayMetrics.FeeProfile profile = QuantIntradayReplayMetrics.FeeProfile.fromAccount(
                new BigDecimal("0.00025"), new BigDecimal("0.0005"), new BigDecimal("0.00001"), true);
        QuantIntradayReplayMetrics.Result result = QuantIntradayReplayMetrics.calculate(
                Arrays.asList(first), 0, new BigDecimal("10.00"), new BigDecimal("10.05"),
                new BigDecimal("10.10"), 1, 1, profile);

        assertEquals(0, new BigDecimal("0.1020").compareTo(result.getFeeCostPct()));
    }

    @Test
    void appliesMinimumCommissionToSmallAccountFill() {
        MinuteKlineVO first = bar("10.00", "10.40", "9.50", "10.20");
        QuantIntradayReplayMetrics.FeeProfile profile = QuantIntradayReplayMetrics.FeeProfile.fromAccount(
                new BigDecimal("0.00025"), new BigDecimal("0.0005"), new BigDecimal("0.00001"),
                new BigDecimal("5"), true);
        QuantIntradayReplayMetrics.Result result = QuantIntradayReplayMetrics.calculate(
                Arrays.asList(first), 0, new BigDecimal("10.00"), new BigDecimal("10.05"),
                new BigDecimal("10.10"), 1, 0, profile);

        // One board lot is only 1,005 yuan, so the 5 yuan minimum dominates commission.
        assertEquals(0, new BigDecimal("0.4985").compareTo(result.getFeeCostPct().setScale(4, java.math.RoundingMode.HALF_UP)));
    }

    @Test
    void usesConfiguredAccountSlippageWhenProvided() {
        QuantIntradayReplayMetrics.FeeProfile profile = QuantIntradayReplayMetrics.FeeProfile.fromAccount(
                new BigDecimal("0.00025"), new BigDecimal("0.0005"), new BigDecimal("0.00001"),
                new BigDecimal("5"), new BigDecimal("0.001"), true);
        assertEquals(new BigDecimal("10.01000000"), profile.slippageAmount(new BigDecimal("10"), true));
    }

    private MinuteKlineVO bar(String open, String high, String low, String close) {
        MinuteKlineVO bar = new MinuteKlineVO();
        bar.setOpenPrice(new BigDecimal(open));
        bar.setHighPrice(new BigDecimal(high));
        bar.setLowPrice(new BigDecimal(low));
        bar.setClosePrice(new BigDecimal(close));
        return bar;
    }
}
