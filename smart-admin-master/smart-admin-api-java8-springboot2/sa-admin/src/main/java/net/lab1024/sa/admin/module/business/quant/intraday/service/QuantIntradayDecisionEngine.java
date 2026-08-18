package net.lab1024.sa.admin.module.business.quant.intraday.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayFeatureVO;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 将日线准入、分钟特征、持仓和风控合成为有限盘中状态。 */
@Component
public class QuantIntradayDecisionEngine {

    private static final List<String> TRADE_ACTIONS = Arrays.asList(
            "BUY_PROBE", "ADD_POSITION", "REDUCE_POSITION", "SELL_EXIT", "STOP_LOSS");

    public Evaluation evaluate(Input input) {
        Evaluation result = new Evaluation();
        QuantIntradayFeatureVO feature = input.getFeature();
        if (!input.isDataValid()) {
            return action(result, "NO_DATA", "数据不足", "实时行情过期或数据质量不合格，停止操作判断");
        }
        BigDecimal price = input.getCurrentPrice();
        if (input.isHeld() && positive(input.getStopLoss()) && positive(price) && price.compareTo(input.getStopLoss()) <= 0) {
            return action(result, "STOP_LOSS", "触发止损", "当前价格已达到日线风险止损边界");
        }
        if (input.isHeld() && "SELL".equals(input.getDailyAction())) {
            return action(result, "SELL_EXIT", "建议退出", "日线方向已经转为卖出，分钟层不得覆盖风险退出");
        }
        if (input.isHeld() && "REDUCE".equals(input.getDailyAction())) {
            return action(result, "REDUCE_POSITION", "参考减仓", "日线评分已进入减仓区间");
        }
        if (!QuantMarketSession.isContinuousTrading(input.getMarketStatus())) {
            return action(result, input.isHeld() ? "HOLD" : "WATCH", input.isHeld() ? "持有观察" : "开盘预判",
                    nonContinuousReason(input));
        }
        if (feature == null || !feature.isSufficient()) {
            return action(result, "NO_DATA", "数据不足", "连续竞价时段有效完成分钟K不足，暂不形成新的模型信号");
        }
        int score = feature.getScore() == null ? 0 : feature.getScore();
        if (input.isHeld() && score <= value(input.getConfig().getSellScore(), 35)) {
            return action(result, "SELL_EXIT", "建议退出", "盘中评分跌至退出阈值且分钟趋势明显转弱");
        }
        if (input.isHeld() && (score <= value(input.getConfig().getReduceScore(), 48) || feature.isBearishTrend())) {
            return action(result, "REDUCE_POSITION", "参考减仓", "盘中量价或短周期趋势转弱");
        }

        if (!input.isBuyAllowed()) {
            return action(result, input.isHeld() ? "HOLD" : "BLOCKED", input.isHeld() ? "持有观察" : "禁止新增买入",
                    "统一买入门禁、策略或账户状态不允许新增仓位");
        }
        int confirms = feature.getConsecutiveAboveVwap() == null ? 0 : feature.getConsecutiveAboveVwap();
        boolean vwapConfirmed = confirms >= value(input.getConfig().getConfirmBars(), 2);
        boolean openingConfirmed = positive(feature.getOpeningRangeHigh()) && positive(price)
                && price.compareTo(feature.getOpeningRangeHigh()) >= 0;
        boolean confirmed = feature.isBullishTrend() && (feature.isVwapReady() ? vwapConfirmed : openingConfirmed);
        if (input.isHeld()) {
            if (("BUY".equals(input.getDailyAction()) || "ADD".equals(input.getDailyAction()))
                    && score >= value(input.getConfig().getAddScore(), 78) && confirmed) {
                return action(result, "ADD_POSITION", "参考加仓", "日线允许加仓，分钟趋势与VWAP连续确认");
            }
            return action(result, "HOLD", "持有观察", "持仓逻辑尚未破坏，当前不需要调整仓位");
        }
        if (!"BUY".equals(input.getDailyAction())) {
            return action(result, "WATCH", "观察", "日线方向尚未达到新增买入条件");
        }
        if (score < value(input.getConfig().getBuyScore(), 72) || !confirmed) {
            return action(result, "WATCH", "等待确认", "盘中评分或连续确认尚未达到试仓条件");
        }
        BigDecimal deviation = feature.getPriceToVwapPct() == null ? BigDecimal.ZERO : feature.getPriceToVwapPct();
        BigDecimal maxDeviation = input.getConfig().getMaxVwapDeviationPct() == null
                ? new BigDecimal("2.5") : input.getConfig().getMaxVwapDeviationPct();
        if (deviation.compareTo(maxDeviation) > 0) {
            return action(result, "WAIT_PULLBACK", "等待回踩", "趋势成立但价格偏离VWAP过大，避免追高");
        }
        return action(result, "BUY_PROBE", "参考试仓", "日线准入、分钟评分、VWAP和短周期趋势均已确认");
    }

    public boolean isTradeReference(String action) { return TRADE_ACTIONS.contains(action); }

    private Evaluation action(Evaluation result, String action, String label, String reason) {
        result.setAction(action);
        result.setActionLabel(label);
        result.getReasons().add(reason);
        return result;
    }

    private String nonContinuousReason(Input input) {
        String status = input.getMarketStatus();
        if (QuantMarketSession.isAuctionOrPreOpen(status)) {
            String daily = input.getDailyAction() == null ? "日线方向待确认" : "日线方向" + input.getDailyAction();
            return "当前处于集合竞价/开盘静默阶段，系统冻结分钟信号，仅基于" + daily + "、昨收和今开做预判；9:30后等待完成分钟K再确认。";
        }
        if ("LUNCH_BREAK".equals(status)) return "当前处于午间休市，行情通常冻结，不形成新的盘中操作参考；13:00后等待新分钟K确认。";
        if ("CLOSED".equals(status)) return "当前已收盘或非交易日，盘中判断只用于复盘，正式信号以收盘日K重新确认。";
        return "当前不是连续交易时段，不形成新的盘中操作参考。";
    }

    private int value(Integer value, int fallback) { return value == null ? fallback : value; }
    private boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }

    @Data
    public static class Input {
        private QuantIntradayStrategyConfigEntity config;
        private QuantIntradayFeatureVO feature;
        private boolean dataValid;
        private String marketStatus;
        private String dailyAction;
        private boolean held;
        private boolean buyAllowed;
        private BigDecimal currentPrice;
        private BigDecimal stopLoss;
    }

    @Data
    public static class Evaluation {
        private String action;
        private String actionLabel;
        private List<String> reasons = new ArrayList<>();
        private List<String> risks = new ArrayList<>();
    }
}
