package net.lab1024.sa.admin.module.business.quant.decision.domain;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BatchBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantTradingCostDefaultsTest {

    @Test
    void researchRoundTripMustMatchPortfolioDefaultProportionalComponents() {
        BatchBacktestForm portfolio = new BatchBacktestForm();
        BigDecimal portfolioRoundTrip = portfolio.getCommissionRate().multiply(BigDecimal.valueOf(2))
                .add(portfolio.getStampDutyRate())
                .add(portfolio.getTransferFeeRate().multiply(BigDecimal.valueOf(2)))
                .add(portfolio.getSlippageRate().multiply(BigDecimal.valueOf(2)));

        assertEquals(new BigDecimal("0.00302"), portfolioRoundTrip);
        assertEquals(portfolioRoundTrip, new FactorLayerValidationForm().getRoundTripCostRate());
        assertTrue(QuantTradingCostDefaults.matchesDefaultRoundTrip(portfolioRoundTrip));
    }
}
