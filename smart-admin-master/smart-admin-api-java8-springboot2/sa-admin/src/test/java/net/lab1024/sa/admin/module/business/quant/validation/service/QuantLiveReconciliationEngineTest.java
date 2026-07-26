package net.lab1024.sa.admin.module.business.quant.validation.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPaperFillEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveTradeEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveValidationAccountEntity;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveTradeComparisonVO;
import net.lab1024.sa.admin.module.business.quant.validation.domain.vo.LiveValidationSummaryVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantLiveReconciliationEngineTest {

    private final QuantLiveReconciliationEngine engine = new QuantLiveReconciliationEngine();

    @Test
    void buyAtHigherPriceShouldProducePositiveAdverseDeviation() {
        LiveTradeComparisonVO result = engine.compare(actual("BUY", "102", "50", "10.20"), paper("BUY", "100", "100", "5"));

        assertEquals(new BigDecimal("2.0000"), result.getExecutionDeviationPct());
        assertEquals(new BigDecimal("50.0000"), result.getQuantityCompletionPct());
        assertEquals(new BigDecimal("0.1500"), result.getFeeRateDeviationPct());
        assertEquals(1L, result.getTradeDateDeviationDays());
    }

    @Test
    void sellAtLowerPriceShouldAlsoProducePositiveAdverseDeviation() {
        LiveTradeComparisonVO result = engine.compare(actual("SELL", "98", "100", "5"), paper("SELL", "100", "100", "5"));

        assertEquals(new BigDecimal("2.0000"), result.getExecutionDeviationPct());
    }

    @Test
    void unmatchedTradeShouldNotInventComparisonMetrics() {
        LiveTradeComparisonVO result = engine.compare(actual("BUY", "10", "100", "5"), null);

        assertEquals("UNMATCHED", result.getMatchStatus());
        assertEquals(null, result.getExecutionDeviationPct());
    }

    @Test
    void summaryShouldWarnWhenStageLimitIsExceededAndNotReady() {
        QuantLiveValidationAccountEntity account = new QuantLiveValidationAccountEntity();
        account.setInitialCapital(new BigDecimal("100000"));
        account.setCapitalStagePct(5);
        account.setStageStartDate(LocalDate.now());
        LiveTradeComparisonVO matched = engine.compare(actual("BUY", "102", "100", "10.20"), paper("BUY", "100", "100", "5"));

        LiveValidationSummaryVO result = engine.summarize(account, Collections.singletonList(matched));

        assertEquals(new BigDecimal("5000.00"), result.getPlannedCapitalLimit());
        assertEquals(new BigDecimal("10210.20"), result.getNetCashOutflow());
        assertEquals(LocalDate.now().plusDays(29), result.getEarliestStageReviewDate());
        assertFalse(result.getStageReviewReady());
        assertTrue(result.getWarnings().stream().anyMatch(item -> item.contains("超过当前5%")));
        assertEquals(1, engine.weekly(Arrays.asList(matched)).size());
    }

    private QuantLiveTradeEntity actual(String side, String price, String quantity, String fee) {
        QuantLiveTradeEntity trade = new QuantLiveTradeEntity();
        trade.setLiveTradeId(1L);
        trade.setSide(side);
        trade.setPrice(new BigDecimal(price));
        trade.setQuantity(new BigDecimal(quantity));
        trade.setAmount(trade.getPrice().multiply(trade.getQuantity()));
        trade.setTotalFee(new BigDecimal(fee));
        trade.setTradeTime(LocalDateTime.of(2026, 7, 28, 9, 35));
        trade.setTradeStatus("ACTIVE");
        return trade;
    }

    private QuantPaperFillEntity paper(String side, String price, String quantity, String fee) {
        QuantPaperFillEntity fill = new QuantPaperFillEntity();
        fill.setFillId(2L);
        fill.setSide(side);
        fill.setFillPrice(new BigDecimal(price));
        fill.setQuantity(new BigDecimal(quantity));
        fill.setAmount(fill.getFillPrice().multiply(fill.getQuantity()));
        fill.setFee(new BigDecimal(fee));
        fill.setTradeDate(LocalDate.of(2026, 7, 27));
        return fill;
    }
}
