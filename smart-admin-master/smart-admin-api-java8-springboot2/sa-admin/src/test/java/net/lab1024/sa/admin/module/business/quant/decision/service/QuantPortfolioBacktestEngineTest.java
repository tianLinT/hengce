package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestOrderVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantPortfolioBacktestEngineTest {

    private final QuantPortfolioBacktestEngine engine = new QuantPortfolioBacktestEngine();

    @Test
    void sharedAccountShouldPreserveFundsAndLimits() {
        PortfolioBacktestResultVO result = engine.run(data(1, 2, 3), config(), form(), benchmark());

        assertTrue(result.getMaxObservedPositionCount() <= 2);
        for (PortfolioBacktestPointVO point : result.getEquityCurve()) {
            assertEquals(0, point.getTotalEquity().compareTo(point.getCash().add(point.getMarketValue())));
            assertTrue(point.getCash().signum() >= 0);
        }
        LocalDate firstBuyDate = result.getOrders().stream().filter(item -> "BUY".equals(item.getSide()) && "FILLED".equals(item.getStatus()))
                .map(PortfolioBacktestOrderVO::getTradeDate).min(LocalDate::compareTo).orElseThrow(AssertionError::new);
        BigDecimal firstDayBuyAmount = result.getOrders().stream().filter(item -> firstBuyDate.equals(item.getTradeDate()))
                .filter(item -> "BUY".equals(item.getSide()) && "FILLED".equals(item.getStatus()))
                .map(PortfolioBacktestOrderVO::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertTrue(firstDayBuyAmount.compareTo(new BigDecimal("50000")) <= 0);
        assertTrue(result.getOrders().stream().anyMatch(item -> "达到最大持仓数量".equals(item.getReason())));
        assertTrue(result.getTotalFee().signum() > 0);
        assertTrue(result.getFeeRatioPct().signum() > 0);
        assertNotNull(result.getExecutionAuditNote());
        assertTrue(result.getExecutionAuditNote().contains("T+1"));
    }

    @Test
    void candidateOrderingShouldNotDependOnInputOrder() {
        List<QuantPortfolioBacktestEngine.SecurityData> ascending = data(1, 2, 3);
        List<QuantPortfolioBacktestEngine.SecurityData> descending = data(3, 2, 1);
        List<String> first = filledBuys(engine.run(ascending, config(), form(), benchmark()));
        List<String> second = filledBuys(engine.run(descending, config(), form(), benchmark()));

        assertEquals(first, second);
    }

    @Test
    void missingBenchmarkShouldRemainExplicitlyMissing() {
        PortfolioBacktestResultVO result = engine.run(data(1), config(), form(), Collections.emptyMap());

        assertEquals("MISSING", result.getBenchmarkStatus());
        assertEquals(null, result.getBenchmarkReturnPct());
        assertEquals(null, result.getExcessReturnPct());
    }

    @Test
    void fullExitShouldRespectCooldownBeforeReentry() {
        QuantFactorConfigEntity config = config();
        config.setMaxHoldingDays(5);
        PortfolioBacktestResultVO result = engine.run(data(1), config, form(), benchmark());
        List<PortfolioBacktestOrderVO> filled = result.getOrders().stream()
                .filter(item -> "FILLED".equals(item.getStatus())).collect(Collectors.toList());

        boolean checkedReentry = false;
        for (int i = 0; i < filled.size(); i++) {
            PortfolioBacktestOrderVO order = filled.get(i);
            if (!"SELL".equals(order.getSide())) continue;
            PortfolioBacktestOrderVO nextBuy = filled.stream().skip(i + 1L).filter(item -> "BUY".equals(item.getSide())).findFirst().orElse(null);
            if (nextBuy != null) {
                assertTrue(ChronoUnit.DAYS.between(order.getTradeDate(), nextBuy.getTradeDate()) > config.getCooldownDays());
                checkedReentry = true;
            }
        }
        assertTrue(checkedReentry);
    }

    @Test
    void historicalStStatusShouldForceExitAndBlockReentry() {
        List<QuantPortfolioBacktestEngine.SecurityData> inputs = data(1);
        LocalDate statusDate = LocalDate.of(2025, 3, 15);
        for (QuantDailyQuoteEntity quote : inputs.get(0).getQuotes()) {
            if (!quote.getTradeDate().isBefore(statusDate)) {
                inputs.get(0).getEligibilityCodes().put(quote.getTradeDate(), "ST_OR_DELISTING");
            }
        }

        PortfolioBacktestResultVO result = engine.run(inputs, config(), form(), benchmark());

        assertTrue(result.getOrders().stream().anyMatch(item -> "SELL".equals(item.getSide())
                && "FILLED".equals(item.getStatus()) && item.getReason().contains("ST或退市")));
        assertTrue(result.getOrders().stream().filter(item -> "BUY".equals(item.getSide())
                && "FILLED".equals(item.getStatus())).noneMatch(item -> !item.getTradeDate().isBefore(statusDate)));
    }

    @Test
    void delistedHoldingWithoutQuoteShouldBeWrittenOffInsteadOfUsingStalePrice() {
        List<QuantPortfolioBacktestEngine.SecurityData> inputs = data(1, 2);
        LocalDate delistDate = LocalDate.of(2025, 3, 15);
        QuantPortfolioBacktestEngine.SecurityData delisted = inputs.get(0);
        delisted.getQuotes().removeIf(item -> !item.getTradeDate().isBefore(delistDate));
        for (LocalDate date = delistDate; !date.isAfter(form().getEndDate()); date = date.plusDays(1)) {
            delisted.getEligibilityCodes().put(date, "NOT_LISTED");
        }

        PortfolioBacktestResultVO result = engine.run(inputs, config(), form(), benchmark());

        assertTrue(result.getOrders().stream().anyMatch(item -> Long.valueOf(1L).equals(item.getSecurityId())
                && "WRITTEN_OFF".equals(item.getStatus()) && item.getReason().contains("零值保守核销")));
        assertTrue(result.getHoldings().stream().filter(item -> Long.valueOf(1L).equals(item.getSecurityId()))
                .noneMatch(item -> !item.getTradeDate().isBefore(delistDate)));
    }

    private List<String> filledBuys(PortfolioBacktestResultVO result) {
        return result.getOrders().stream().filter(item -> "BUY".equals(item.getSide()) && "FILLED".equals(item.getStatus()))
                .map(item -> item.getTradeDate() + ":" + item.getSecurityId()).collect(Collectors.toList());
    }

    private List<QuantPortfolioBacktestEngine.SecurityData> data(long... ids) {
        List<QuantPortfolioBacktestEngine.SecurityData> result = new ArrayList<>();
        for (long id : ids) {
            QuantSecurityEntity security = new QuantSecurityEntity();
            security.setSecurityId(id); security.setSymbol(String.format("600%03d.SH", id));
            security.setCode(String.format("600%03d", id)); security.setSecurityName("测试" + id);
            security.setSecurityType("STOCK"); security.setMarket("SH"); security.setT0AllowedFlag(false);
            result.add(new QuantPortfolioBacktestEngine.SecurityData(security, quotes(id)));
        }
        return result;
    }

    private List<QuantDailyQuoteEntity> quotes(long seed) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        BigDecimal previous = null;
        for (int i = 0; i < 90; i++) {
            BigDecimal close = new BigDecimal("10").add(BigDecimal.valueOf(i).multiply(new BigDecimal("0.08")))
                    .add(BigDecimal.valueOf(seed).multiply(new BigDecimal("0.001")));
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setTradeDate(LocalDate.of(2025, 1, 1).plusDays(i)); quote.setOpenPrice(close.subtract(new BigDecimal("0.02")));
            quote.setHighPrice(close.add(new BigDecimal("0.12"))); quote.setLowPrice(close.subtract(new BigDecimal("0.12")));
            quote.setClosePrice(close); quote.setPrevClose(previous); quote.setVolume(100000L + i * 1000L);
            quote.setAmount(close.multiply(BigDecimal.valueOf(100000L + i * 1000L))); previous = close; result.add(quote);
        }
        return result;
    }

    private PortfolioBacktestForm form() {
        PortfolioBacktestForm form = new PortfolioBacktestForm();
        form.setStartDate(LocalDate.of(2025, 3, 5)); form.setEndDate(LocalDate.of(2025, 3, 28));
        form.setInitialCapital(new BigDecimal("100000")); form.setMaxTotalPositionPct(new BigDecimal("50"));
        form.setMaxSinglePositionPct(new BigDecimal("30")); form.setRiskBudgetPct(new BigDecimal("10"));
        form.setMaxPositions(2); form.setSlippageRate(BigDecimal.ZERO); return form;
    }

    private QuantFactorConfigEntity config() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(30); config.setMomentumWeight(20); config.setVolumeWeight(15); config.setRiskWeight(20); config.setStabilityWeight(15);
        config.setBuyScore(60); config.setHoldScore(50); config.setSellScore(40); config.setReducePositionPct(50);
        config.setAtrStopMultiplier(new BigDecimal("2")); config.setAtrTakeProfitMultiplier(new BigDecimal("4"));
        config.setMaxHoldingDays(20); config.setCooldownDays(3); return config;
    }

    private Map<LocalDate, BigDecimal> benchmark() {
        Map<LocalDate, BigDecimal> result = new LinkedHashMap<>();
        for (int i = 0; i < 90; i++) result.put(LocalDate.of(2025, 1, 1).plusDays(i), new BigDecimal("100").add(BigDecimal.valueOf(i)));
        return result;
    }
}
