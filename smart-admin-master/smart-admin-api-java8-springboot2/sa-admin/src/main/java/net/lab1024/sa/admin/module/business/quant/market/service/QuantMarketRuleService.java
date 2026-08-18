package net.lab1024.sa.admin.module.business.quant.market.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * A股市场可交易规则的统一入口。
 *
 * <p>这里采用保守口径：数据源没有明确给出封单、停牌公告或精确涨跌停价时，
 * 只根据标的类型、市场和价格行为做交易保护，避免回测或盘中建议产生“看起来能成交、实际买不进/卖不出”的假信号。</p>
 */
@Service
public class QuantMarketRuleService {

    private static final BigDecimal LIMIT_TOLERANCE = new BigDecimal("0.001");

    @Autowired(required = false)
    private QuantLimitPriceLookup limitPriceLookup;

    public boolean isStock(QuantSecurityEntity security) {
        return security != null && "STOCK".equalsIgnoreCase(security.getSecurityType());
    }

    public boolean isEtf(QuantSecurityEntity security) {
        return security != null && "ETF".equalsIgnoreCase(security.getSecurityType());
    }

    public boolean isConvertibleBond(QuantSecurityEntity security) {
        if (security == null) return false;
        String type = StringUtils.defaultString(security.getSecurityType()).toUpperCase();
        String code = StringUtils.defaultString(security.getCode());
        String name = StringUtils.defaultString(security.getSecurityName());
        return "CBOND".equals(type) || "CONVERTIBLE_BOND".equals(type)
                || name.contains("转债") || code.startsWith("11") || code.startsWith("12");
    }

    public boolean isBeijingExchange(QuantSecurityEntity security) {
        if (security == null) return false;
        String code = StringUtils.defaultString(security.getCode());
        return "BJ".equalsIgnoreCase(security.getMarket()) || code.startsWith("8") || code.startsWith("4");
    }

    public boolean isBoardLotSecurity(QuantSecurityEntity security) {
        return isStock(security) || isEtf(security);
    }

    public boolean isT0Allowed(QuantSecurityEntity security) {
        if (security == null) return false;
        if (Boolean.TRUE.equals(security.getT0AllowedFlag())) return true;
        return isConvertibleBond(security);
    }

    public boolean isSuspendedLike(QuantDailyQuoteEntity quote) {
        if (quote == null) return true;
        if (!positive(quote.getOpenPrice()) || !positive(quote.getHighPrice())
                || !positive(quote.getLowPrice()) || !positive(quote.getClosePrice())) {
            return true;
        }
        return quote.getVolume() == null || quote.getVolume() <= 0;
    }

    public boolean isSuspendedLike(RealtimeQuoteVO quote) {
        if (quote == null || !positive(quote.getLastPrice())) return true;
        boolean noVolume = quote.getVolume() == null || quote.getVolume() <= 0;
        boolean noAmount = quote.getAmount() == null || quote.getAmount().signum() <= 0;
        return noVolume && noAmount;
    }

    public PriceBand priceBand(QuantSecurityEntity security, QuantDailyQuoteEntity quote) {
        if (security == null || quote == null || !positive(quote.getPrevClose())) return null;
        if (isConvertibleBond(security)) return null;
        QuantLimitPriceLookup.LimitPrice exact = limitPriceLookup == null ? null
                : limitPriceLookup.find(security.getSecurityId(), quote.getTradeDate());
        if (exact != null && exact.getUpper() != null && exact.getLower() != null) {
            return new PriceBand(exact.getUpper(), exact.getLower(), "ZHITU");
        }
        BigDecimal rate = limitRate(security);
        if (rate == null) return null;
        return estimateBand(quote.getPrevClose(), rate);
    }

    public PriceBand priceBand(QuantSecurityEntity security, RealtimeQuoteVO quote) {
        if (security == null || quote == null) return null;
        if (positive(quote.getUpperLimitPrice()) && positive(quote.getLowerLimitPrice())) {
            return new PriceBand(quote.getUpperLimitPrice(), quote.getLowerLimitPrice(), "REALTIME");
        }
        if (!positive(quote.getPrevClose()) || isConvertibleBond(security)) return null;
        BigDecimal rate = limitRate(security);
        if (rate == null) return null;
        return estimateBand(quote.getPrevClose(), rate);
    }

    public boolean lockedLimitUp(QuantSecurityEntity security, QuantDailyQuoteEntity quote) {
        PriceBand band = priceBand(security, quote);
        return band != null && quote != null
                && atOrAbove(quote.getOpenPrice(), band.getUpper())
                && atOrAbove(quote.getLowPrice(), band.getUpper());
    }

    public boolean lockedLimitDown(QuantSecurityEntity security, QuantDailyQuoteEntity quote) {
        PriceBand band = priceBand(security, quote);
        return band != null && quote != null
                && atOrBelow(quote.getOpenPrice(), band.getLower())
                && atOrBelow(quote.getHighPrice(), band.getLower());
    }

    public boolean atUpperLimit(QuantSecurityEntity security, RealtimeQuoteVO quote) {
        PriceBand band = priceBand(security, quote);
        return band != null && quote != null && atOrAbove(quote.getLastPrice(), band.getUpper());
    }

    public boolean atLowerLimit(QuantSecurityEntity security, RealtimeQuoteVO quote) {
        PriceBand band = priceBand(security, quote);
        return band != null && quote != null && atOrBelow(quote.getLastPrice(), band.getLower());
    }

    public BigDecimal limitRate(QuantSecurityEntity security) {
        if (security == null) return null;
        if (isConvertibleBond(security)) return null;
        String name = StringUtils.defaultString(security.getSecurityName()).toUpperCase();
        String code = StringUtils.defaultString(security.getCode());
        if (isStock(security)) {
            if (name.contains("ST")) return new BigDecimal("0.05");
            if (code.startsWith("300") || code.startsWith("301") || code.startsWith("688") || code.startsWith("689")) {
                return new BigDecimal("0.20");
            }
            if (isBeijingExchange(security)) return new BigDecimal("0.30");
            return new BigDecimal("0.10");
        }
        if (isEtf(security)) return new BigDecimal("0.10");
        return null;
    }

    private PriceBand estimateBand(BigDecimal prevClose, BigDecimal rate) {
        return new PriceBand(
                prevClose.multiply(BigDecimal.ONE.add(rate)).setScale(2, RoundingMode.HALF_UP),
                prevClose.multiply(BigDecimal.ONE.subtract(rate)).setScale(2, RoundingMode.HALF_UP),
                "RULE_ESTIMATE");
    }

    private boolean atOrAbove(BigDecimal price, BigDecimal limit) {
        return positive(price) && positive(limit) && price.compareTo(limit.subtract(LIMIT_TOLERANCE)) >= 0;
    }

    private boolean atOrBelow(BigDecimal price, BigDecimal limit) {
        return positive(price) && positive(limit) && price.compareTo(limit.add(LIMIT_TOLERANCE)) <= 0;
    }

    private boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    @Data
    public static class PriceBand {
        private final BigDecimal upper;
        private final BigDecimal lower;
        private final String source;
    }
}