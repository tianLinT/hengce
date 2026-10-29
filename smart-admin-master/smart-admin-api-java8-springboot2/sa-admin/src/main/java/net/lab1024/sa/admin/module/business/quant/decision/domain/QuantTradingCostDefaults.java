package net.lab1024.sa.admin.module.business.quant.decision.domain;

import java.math.BigDecimal;

/** Shared proportional trading-cost assumptions for research and portfolio backtests. */
public final class QuantTradingCostDefaults {

    public static final String MODEL_CODE = "A_SHARE_DEFAULT_PROPORTIONAL_V1";
    public static final BigDecimal COMMISSION_RATE = new BigDecimal("0.00025");
    public static final BigDecimal MINIMUM_COMMISSION = new BigDecimal("5");
    public static final BigDecimal STAMP_DUTY_RATE = new BigDecimal("0.0005");
    public static final BigDecimal TRANSFER_FEE_RATE = new BigDecimal("0.00001");
    public static final BigDecimal SLIPPAGE_RATE = new BigDecimal("0.001");
    public static final BigDecimal PROPORTIONAL_ROUND_TRIP_RATE = COMMISSION_RATE.multiply(BigDecimal.valueOf(2))
            .add(STAMP_DUTY_RATE)
            .add(TRANSFER_FEE_RATE.multiply(BigDecimal.valueOf(2)))
            .add(SLIPPAGE_RATE.multiply(BigDecimal.valueOf(2)));

    private QuantTradingCostDefaults() {
    }

    public static boolean matchesDefaultRoundTrip(BigDecimal value) {
        return value != null && value.compareTo(PROPORTIONAL_ROUND_TRIP_RATE) == 0;
    }
}
