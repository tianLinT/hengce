package net.lab1024.sa.admin.module.business.quant.intraday.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketRuleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 独立评估市场能否成交，不覆盖模型原始风险方向。 */
@Component
public class QuantTradabilityEvaluator {

    private static final BigDecimal STRONG_SEAL_RATIO = new BigDecimal("0.10");
    private static final BigDecimal EXTREME_SEAL_RATIO = new BigDecimal("0.30");

    private QuantMarketRuleService marketRuleService = new QuantMarketRuleService();

    @Autowired(required = false)
    public void setMarketRuleService(QuantMarketRuleService marketRuleService) {
        if (marketRuleService != null) this.marketRuleService = marketRuleService;
    }

    public Result evaluate(RealtimeMarketSnapshotVO snapshot, List<MinuteKlineVO> bars,
            QuantIntradayStrategyConfigEntity config, String action, boolean priceBasisValid, boolean dataValid) {
        return evaluate(null, snapshot, bars, config, action, priceBasisValid, dataValid);
    }

    public Result evaluate(QuantSecurityEntity security, RealtimeMarketSnapshotVO snapshot, List<MinuteKlineVO> bars,
            QuantIntradayStrategyConfigEntity config, String action, boolean priceBasisValid, boolean dataValid) {
        if (!priceBasisValid) return blocked("PRICE_BASIS_MISMATCH", "日线指标价与实时交易价口径无法对齐");
        if (!dataValid || snapshot == null || snapshot.getQuote() == null) return blocked("STALE_QUOTE", "实时行情缺失或已经过期");
        if (!QuantMarketSession.isContinuousTrading(snapshot.getMarketStatus())) {
            return blocked(QuantMarketSession.isAuctionOrPreOpen(snapshot.getMarketStatus()) ? "AUCTION_ONLY" : "MARKET_CLOSED", "当前不是连续竞价时段");
        }
        RealtimeQuoteVO quote = snapshot.getQuote();
        BigDecimal price = quote.getLastPrice();
        if (!positive(price)) return blocked("STALE_QUOTE", "当前价格无效");
        if (marketRuleService.isSuspendedLike(quote)) return blocked("SUSPENDED_OR_NO_TRADE", "当前盘口无有效成交量/成交额，按疑似停牌或无成交处理");
        if (isBuy(action) && atUpperLimit(security, quote)) return limitBlocked("LIMIT_UP_PRICE", quote, true);
        if (isSell(action) && atLowerLimit(security, quote)) return limitBlocked("LIMIT_DOWN_PRICE", quote, false);
        if (isBuy(action) && brokeUpperLimit(security, quote)) return blocked("LIMIT_UP_BROKEN_RISK", "盘中曾触及涨停但当前已经打开，属于炸板/弱封风险，保守禁止新增买入");
        BigDecimal minimum = config.getMinAvgMinuteAmount() == null ? BigDecimal.ZERO : config.getMinAvgMinuteAmount();
        BigDecimal average = averageAmount(bars, 20);
        if (minimum.signum() > 0 && average.compareTo(minimum) < 0) return blocked("LOW_LIQUIDITY", "最近完成分钟K平均成交额低于策略门槛");
        Result result = new Result(); result.setTradability("TRADEABLE"); result.setExecutable(true); result.setAverageMinuteAmount(average); result.setLimitOrderRatio(limitOrderRatio(quote)); return result;
    }

    public BigDecimal maxReferenceAmount(Result result, QuantIntradayStrategyConfigEntity config) {
        if (result == null || result.getAverageMinuteAmount() == null || config.getMaxParticipationPct() == null) return null;
        return result.getAverageMinuteAmount().multiply(config.getMaxParticipationPct())
                .divide(new BigDecimal("100"), 2, RoundingMode.DOWN);
    }

    private Result blocked(String code, String reason) { Result result = new Result(); result.setTradability(code); result.setExecutable(false); result.setBlockReason(reason); result.setAverageMinuteAmount(BigDecimal.ZERO); return result; }

    private Result limitBlocked(String fallbackCode, RealtimeQuoteVO quote, boolean upper) {
        BigDecimal ratio = limitOrderRatio(quote);
        boolean strongSeal = ratio != null && ratio.compareTo(STRONG_SEAL_RATIO) >= 0;
        boolean extremeSeal = ratio != null && ratio.compareTo(EXTREME_SEAL_RATIO) >= 0;
        boolean weakSeal = ratio != null && ratio.signum() >= 0 && !strongSeal;
        String code = upper ? (extremeSeal ? "LIMIT_UP_STRONG_SEAL" : strongSeal ? "LIMIT_UP_SEALED" : weakSeal ? "LIMIT_UP_WEAK_SEAL" : "LIMIT_UP_PRICE")
                : (extremeSeal ? "LIMIT_DOWN_STRONG_SEAL" : strongSeal ? "LIMIT_DOWN_SEALED" : weakSeal ? "LIMIT_DOWN_WEAK_SEAL" : "LIMIT_DOWN_PRICE");
        String ratioText = ratio == null ? "封单比不可得" : "封单比约" + ratio.multiply(new BigDecimal("100")).setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
        String reason;
        if (upper) {
            reason = "当前价格触及涨停，" + ratioText + "；买入可能排队无法成交，封单偏弱时还面临炸板风险，保守禁止新增买入";
        } else {
            reason = "当前价格触及跌停，" + ratioText + "；退出风险仍需提示，但不能标记为可稳定成交";
        }
        Result result = blocked(code == null ? fallbackCode : code, reason);
        result.setLimitOrderRatio(ratio);
        return result;
    }

    private BigDecimal limitOrderRatio(RealtimeQuoteVO quote) {
        if (quote == null) return null;
        if (quote.getLimitOrderRatio() != null) return quote.getLimitOrderRatio();
        if (quote.getVolume() == null || quote.getVolume() <= 0) return null;
        Long sealVolume = null;
        if (positive(quote.getUpperLimitPrice()) && positive(quote.getLastPrice())
                && quote.getLastPrice().compareTo(quote.getUpperLimitPrice().subtract(new BigDecimal("0.001"))) >= 0) {
            sealVolume = quote.getBid1Volume();
        } else if (positive(quote.getLowerLimitPrice()) && positive(quote.getLastPrice())
                && quote.getLastPrice().compareTo(quote.getLowerLimitPrice().add(new BigDecimal("0.001"))) <= 0) {
            sealVolume = quote.getAsk1Volume();
        }
        if (sealVolume == null || sealVolume <= 0) return null;
        return BigDecimal.valueOf(sealVolume).divide(BigDecimal.valueOf(quote.getVolume()), 4, RoundingMode.HALF_UP);
    }
    private boolean brokeUpperLimit(QuantSecurityEntity security, RealtimeQuoteVO quote) {
        if (quote == null || !positive(quote.getHighPrice()) || !positive(quote.getLastPrice())) return false;
        BigDecimal upper = null;
        if (security != null) {
            QuantMarketRuleService.PriceBand band = marketRuleService.priceBand(security, quote);
            if (band != null) upper = band.getUpper();
        }
        if (!positive(upper)) upper = quote.getUpperLimitPrice();
        return positive(upper)
                && quote.getHighPrice().compareTo(upper.subtract(new BigDecimal("0.001"))) >= 0
                && quote.getLastPrice().compareTo(upper.subtract(new BigDecimal("0.001"))) < 0;
    }
    private boolean atUpperLimit(QuantSecurityEntity security, RealtimeQuoteVO quote) {
        if (security != null) return marketRuleService.atUpperLimit(security, quote);
        return positive(quote.getUpperLimitPrice()) && quote.getLastPrice().compareTo(quote.getUpperLimitPrice().subtract(new BigDecimal("0.001"))) >= 0;
    }
    private boolean atLowerLimit(QuantSecurityEntity security, RealtimeQuoteVO quote) {
        if (security != null) return marketRuleService.atLowerLimit(security, quote);
        return positive(quote.getLowerLimitPrice()) && quote.getLastPrice().compareTo(quote.getLowerLimitPrice().add(new BigDecimal("0.001"))) <= 0;
    }
    private boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
    private boolean isBuy(String action) { return "BUY_PROBE".equals(action) || "ADD_POSITION".equals(action); }
    private boolean isSell(String action) { return "REDUCE_POSITION".equals(action) || "SELL_EXIT".equals(action) || "STOP_LOSS".equals(action); }
    private BigDecimal averageAmount(List<MinuteKlineVO> bars, int limit) {
        if (bars == null || bars.isEmpty()) return BigDecimal.ZERO;
        BigDecimal sum = BigDecimal.ZERO; int count = 0;
        for (int i = Math.max(0, bars.size() - limit); i < bars.size(); i++) {
            BigDecimal amount = bars.get(i).getAmount();
            if (amount != null && amount.signum() >= 0) { sum = sum.add(amount); count++; }
        }
        return count == 0 ? BigDecimal.ZERO : sum.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    @Data
    public static class Result {
        private String tradability;
        private boolean executable;
        private String blockReason;
        private BigDecimal averageMinuteAmount;
        private BigDecimal limitOrderRatio;
    }
}