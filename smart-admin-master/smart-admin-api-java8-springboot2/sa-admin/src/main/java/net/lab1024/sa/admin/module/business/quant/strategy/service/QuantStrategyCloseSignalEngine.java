package net.lab1024.sa.admin.module.business.quant.strategy.service;

import com.alibaba.fastjson.JSONObject;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/** 使用指定收盘日及此前日K计算自定义均线策略信号。 */
@Component
public class QuantStrategyCloseSignalEngine {

    private static final List<String> ACTIONS = Arrays.asList(
            "WATCH", "TREND_UP", "BUY_WATCH", "REDUCE", "CLEAR", "RISK");

    public Result evaluate(String ruleJson, LocalDate tradeDate, List<QuantDailyQuoteEntity> descendingQuotes) {
        if (tradeDate == null || descendingQuotes == null || descendingQuotes.isEmpty()) return null;
        JSONObject rule = JSONObject.parseObject(ruleJson);
        int shortPeriod = rule.getIntValue("shortPeriod");
        int longPeriod = rule.getIntValue("longPeriod");
        if (shortPeriod < 2 || longPeriod <= shortPeriod || longPeriod > 500) {
            throw new IllegalArgumentException("均线周期配置不合法");
        }
        QuantDailyQuoteEntity latest = descendingQuotes.get(0);
        if (!tradeDate.equals(latest.getTradeDate()) || !positive(latest.getClosePrice())
                || descendingQuotes.size() < longPeriod) return null;
        BigDecimal shortMa = average(descendingQuotes, shortPeriod);
        BigDecimal longMa = average(descendingQuotes, longPeriod);
        if (shortMa == null || longMa == null) return null;
        String type;
        String message;
        if (latest.getClosePrice().compareTo(longMa) < 0) {
            type = action(rule, "belowLongAction");
            message = "收盘价跌破MA" + longPeriod + "，中长期趋势风险上升";
        } else if (latest.getClosePrice().compareTo(shortMa) < 0) {
            type = action(rule, "belowShortAction");
            message = "收盘价跌破MA" + shortPeriod + "，进入减仓观察";
        } else {
            type = action(rule, "aboveBothAction");
            message = "收盘价位于MA" + shortPeriod + "和MA" + longPeriod + "之上";
        }
        Result result = new Result();
        result.setSignalType(type);
        result.setMessage(message);
        result.setTriggerPrice(latest.getClosePrice());
        result.setShortMa(shortMa);
        result.setLongMa(longMa);
        result.setSourceTimestamp(latest.getSourceTimestamp());
        return result;
    }

    private String action(JSONObject rule, String name) {
        String action = rule.getString(name);
        if (!ACTIONS.contains(action)) throw new IllegalArgumentException("策略动作不合法：" + action);
        return action;
    }

    private BigDecimal average(List<QuantDailyQuoteEntity> quotes, int count) {
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = 0; i < count; i++) {
            BigDecimal close = quotes.get(i).getClosePrice();
            if (!positive(close)) return null;
            sum = sum.add(close);
        }
        return sum.divide(BigDecimal.valueOf(count), 4, RoundingMode.HALF_UP);
    }

    private boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    @Data
    public static class Result {
        private String signalType;
        private String message;
        private BigDecimal triggerPrice;
        private BigDecimal shortMa;
        private BigDecimal longMa;
        private Long sourceTimestamp;
    }
}
