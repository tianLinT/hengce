package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestWindowVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantRollingBacktestEngineTest {

    private final QuantRollingBacktestEngine engine = new QuantRollingBacktestEngine();

    @Test
    void validationWindowsShouldBeOrderedAndNonOverlapping() {
        List<QuantRollingBacktestEngine.WindowRange> windows = engine.buildWindows(
                LocalDate.of(2020, 1, 1), LocalDate.of(2022, 12, 31), 12, 3, 3, 6);

        assertEquals(6, windows.size());
        assertEquals(LocalDate.of(2021, 7, 1), windows.get(0).getValidationStart());
        assertEquals(LocalDate.of(2022, 12, 31), windows.get(5).getValidationEnd());
        for (int i = 1; i < windows.size(); i++) {
            assertTrue(windows.get(i).getValidationStart().isAfter(windows.get(i - 1).getValidationEnd()));
        }
        assertTrue(engine.buildWindows(LocalDate.of(2020, 1, 1), LocalDate.of(2022, 12, 31), 12, 6, 3, 6).isEmpty());
    }

    @Test
    void stableWindowsShouldOnlyReachPaperTradingConclusion() {
        RollingBacktestResultVO result = new RollingBacktestResultVO();
        result.setSensitivityRisk(false);
        for (int i = 0; i < 3; i++) result.getWindows().add(window(true, "8", "2", "-6"));

        engine.summarize(result);

        assertEquals("READY_FOR_PAPER", result.getConclusion());
        assertEquals("可进入模拟盘", result.getConclusionLabel());
        assertFalse(result.getDescription().contains("实盘交易"));
    }

    @Test
    void parameterSignReversalShouldBeSensitiveAndWindowShouldExposeRegime() {
        assertTrue(engine.sensitivityRisk(new BigDecimal("3"), Arrays.asList(new BigDecimal("-4"), new BigDecimal("8"))));
        assertFalse(engine.sensitivityRisk(new BigDecimal("3"), Arrays.asList(new BigDecimal("2.5"), new BigDecimal("3.5"))));

        QuantRollingBacktestEngine.WindowRange range = new QuantRollingBacktestEngine.WindowRange(1,
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31),
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 3, 31));
        PortfolioBacktestResultVO portfolio = portfolioResult();
        RollingBacktestWindowVO window = engine.evaluateWindow(range, portfolio, portfolio);

        assertTrue(window.getQualified());
        assertEquals("上涨市场", window.getMarketRegimeLabel());
    }

    private RollingBacktestWindowVO window(boolean qualified, String value, String excess, String drawdown) {
        RollingBacktestWindowVO result = new RollingBacktestWindowVO();
        result.setQualified(qualified); result.setValidationReturnPct(new BigDecimal(value));
        result.setBenchmarkReturnPct(new BigDecimal("6")); result.setExcessReturnPct(new BigDecimal(excess));
        result.setMaxDrawdownPct(new BigDecimal(drawdown)); return result;
    }

    private PortfolioBacktestResultVO portfolioResult() {
        PortfolioBacktestResultVO result = new PortfolioBacktestResultVO();
        result.setBenchmarkStatus("AVAILABLE"); result.setTotalReturnPct(new BigDecimal("10"));
        result.setBenchmarkReturnPct(new BigDecimal("6")); result.setExcessReturnPct(new BigDecimal("4"));
        result.setMaxDrawdownPct(new BigDecimal("-8")); result.setSharpeRatio(new BigDecimal("1.2")); result.setTradeCount(5);
        for (int i = 0; i < 5; i++) {
            PortfolioBacktestPointVO point = new PortfolioBacktestPointVO();
            point.setTradeDate(LocalDate.of(2025, 1, 1).plusDays(i));
            point.setBenchmarkEquity(new BigDecimal("100000").add(BigDecimal.valueOf(i * 50L)));
            result.getEquityCurve().add(point);
        }
        return result;
    }
}
