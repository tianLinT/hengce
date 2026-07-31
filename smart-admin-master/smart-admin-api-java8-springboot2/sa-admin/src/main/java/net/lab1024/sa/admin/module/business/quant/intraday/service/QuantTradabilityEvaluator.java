package net.lab1024.sa.admin.module.business.quant.intraday.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 独立评估市场能否成交，不覆盖模型原始风险方向。 */
@Component
public class QuantTradabilityEvaluator {

    public Result evaluate(RealtimeMarketSnapshotVO snapshot, List<MinuteKlineVO> bars,
            QuantIntradayStrategyConfigEntity config, String action, boolean priceBasisValid, boolean dataValid) {
        if (!priceBasisValid) return blocked("PRICE_BASIS_MISMATCH", "日线指标价与实时交易价口径无法对齐");
        if (!dataValid || snapshot == null || snapshot.getQuote() == null) return blocked("STALE_QUOTE", "实时行情缺失或已经过期");
        if (!QuantMarketSession.isContinuousTrading(snapshot.getMarketStatus())) {
            return blocked(QuantMarketSession.isAuctionOrPreOpen(snapshot.getMarketStatus()) ? "AUCTION_ONLY" : "MARKET_CLOSED", "当前不是连续竞价时段");
        }
        RealtimeQuoteVO quote = snapshot.getQuote();
        BigDecimal price = quote.getLastPrice();
        if (!positive(price)) return blocked("STALE_QUOTE", "当前价格无效");
        if (isBuy(action) && atUpperLimit(price, quote.getUpperLimitPrice())) return blocked("LIMIT_UP_PRICE", "当前价格已触及涨停，缺少可靠封单盘口时保守禁止新增买入");
        if (isSell(action) && atLowerLimit(price, quote.getLowerLimitPrice())) return blocked("LIMIT_DOWN_PRICE", "当前价格已触及跌停，保留退出风险但不能标记为可成交");
        BigDecimal minimum = config.getMinAvgMinuteAmount() == null ? BigDecimal.ZERO : config.getMinAvgMinuteAmount();
        BigDecimal average = averageAmount(bars, 20);
        if (minimum.signum() > 0 && average.compareTo(minimum) < 0) return blocked("LOW_LIQUIDITY", "最近完成分钟K平均成交额低于策略门槛");
        Result result = new Result(); result.setTradability("TRADEABLE"); result.setExecutable(true); result.setAverageMinuteAmount(average); return result;
    }

    public BigDecimal maxReferenceAmount(Result result, QuantIntradayStrategyConfigEntity config) {
        if (result == null || result.getAverageMinuteAmount() == null || config.getMaxParticipationPct() == null) return null;
        return result.getAverageMinuteAmount().multiply(config.getMaxParticipationPct())
                .divide(new BigDecimal("100"), 2, RoundingMode.DOWN);
    }

    private Result blocked(String code, String reason) { Result result = new Result(); result.setTradability(code); result.setExecutable(false); result.setBlockReason(reason); result.setAverageMinuteAmount(BigDecimal.ZERO); return result; }
    private boolean atUpperLimit(BigDecimal price, BigDecimal limit) { return positive(limit) && price.compareTo(limit.subtract(new BigDecimal("0.001"))) >= 0; }
    private boolean atLowerLimit(BigDecimal price, BigDecimal limit) { return positive(limit) && price.compareTo(limit.add(new BigDecimal("0.001"))) <= 0; }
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
    }
}
