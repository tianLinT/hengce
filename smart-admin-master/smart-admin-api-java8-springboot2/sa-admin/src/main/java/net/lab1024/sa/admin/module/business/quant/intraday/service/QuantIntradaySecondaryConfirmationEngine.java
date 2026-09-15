package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 计算5分钟信号之后的1分钟二次确认，不允许使用信号形成前的数据。
 */
public final class QuantIntradaySecondaryConfirmationEngine {

    private QuantIntradaySecondaryConfirmationEngine() {
    }

    public static Result evaluate(List<MinuteKlineVO> bars, LocalDateTime signalTime,
                                  LocalDateTime asOfTime, String action, int requiredBars) {
        if (!isTradeAction(action)) return Result.notApplicable();
        if (bars == null || bars.isEmpty() || signalTime == null || asOfTime == null
                || !asOfTime.isAfter(signalTime)) return Result.unavailable();
        int required = Math.max(1, Math.min(6, requiredBars));
        List<MinuteKlineVO> eligible = new ArrayList<>();
        for (MinuteKlineVO bar : bars) {
            if (bar == null || end(bar) == null || !end(bar).isAfter(signalTime)
                    || end(bar).isAfter(asOfTime)) continue;
            if (!valid(bar)) continue;
            eligible.add(bar);
        }
        eligible.sort(Comparator.comparing(QuantIntradaySecondaryConfirmationEngine::end));
        if (eligible.size() < required) return Result.insufficient(eligible.size(), required);
        List<MinuteKlineVO> recent = eligible.subList(0, required);
        if (!continuous(signalTime, recent)) return Result.gapped(recent.size(), required, end(recent.get(recent.size() - 1)));
        boolean bullish = "BUY_PROBE".equals(action) || "ADD_POSITION".equals(action);
        int aligned = 0;
        for (MinuteKlineVO bar : recent) {
            boolean up = bar.getClosePrice().compareTo(bar.getOpenPrice()) >= 0;
            if (bullish == up) aligned++;
        }
        boolean confirmed = aligned == required && monotonic(recent, bullish);
        String status = confirmed ? "CONFIRMED" : "REJECTED";
        String note = confirmed ? (bullish ? "信号后1分钟K连续收阳且收盘价递进" : "信号后1分钟K连续收阴且收盘价递进")
                : (bullish ? "信号后1分钟K未形成连续向上确认" : "信号后1分钟K未形成连续向下确认");
        return new Result(status, recent.size(), end(recent.get(recent.size() - 1)), note);
    }

    public static boolean requiresBuyGate(boolean shadowMode, String action) {
        return !shadowMode && ("BUY_PROBE".equals(action) || "ADD_POSITION".equals(action));
    }

    public static boolean allowsReference(boolean shadowMode, String action, Result result) {
        return !requiresBuyGate(shadowMode, action) || result != null && result.isConfirmed();
    }

    private static boolean isTradeAction(String action) {
        return "BUY_PROBE".equals(action) || "ADD_POSITION".equals(action)
                || "REDUCE_POSITION".equals(action) || "SELL_EXIT".equals(action)
                || "STOP_LOSS".equals(action);
    }

    private static boolean monotonic(List<MinuteKlineVO> bars, boolean bullish) {
        for (int i = 1; i < bars.size(); i++) {
            MinuteKlineVO previous = bars.get(i - 1);
            MinuteKlineVO current = bars.get(i);
            int comparison = current.getClosePrice().compareTo(previous.getClosePrice());
            if (bullish ? comparison < 0 : comparison > 0) return false;
        }
        return true;
    }

    private static boolean continuous(LocalDateTime signalTime, List<MinuteKlineVO> bars) {
        LocalDateTime previous = signalTime;
        for (MinuteKlineVO bar : bars) {
            long seconds = java.time.Duration.between(previous, end(bar)).getSeconds();
            if (seconds <= 0 || seconds > 90) return false;
            previous = end(bar);
        }
        return true;
    }

    private static boolean valid(MinuteKlineVO bar) {
        BigDecimal open = bar.getOpenPrice();
        BigDecimal high = bar.getHighPrice();
        BigDecimal low = bar.getLowPrice();
        BigDecimal close = bar.getClosePrice();
        return open != null && high != null && low != null && close != null
                && open.signum() > 0 && high.compareTo(low) >= 0
                && high.compareTo(open) >= 0 && high.compareTo(close) >= 0
                && low.compareTo(open) <= 0 && low.compareTo(close) <= 0;
    }

    private static LocalDateTime end(MinuteKlineVO bar) {
        return bar.getBarEnd() == null ? bar.getTime() : bar.getBarEnd();
    }

    public static final class Result {
        private final String status;
        private final int barCount;
        private final LocalDateTime evaluatedAt;
        private final String note;

        private Result(String status, int barCount, LocalDateTime evaluatedAt, String note) {
            this.status = status;
            this.barCount = barCount;
            this.evaluatedAt = evaluatedAt;
            this.note = note;
        }

        static Result notApplicable() { return new Result("NOT_APPLICABLE", 0, null, "非交易类动作不执行1分钟确认"); }
        static Result unavailable() { return new Result("UNAVAILABLE", 0, null, "信号之后没有可用1分钟K"); }
        static Result insufficient(int actual, int required) {
            return new Result("INSUFFICIENT", actual, null, "信号之后1分钟有效K不足" + required + "根，仅有" + actual + "根");
        }
        static Result gapped(int actual, int required, LocalDateTime evaluatedAt) {
            return new Result("GAPPED", actual, evaluatedAt,
                    "信号之后的1分钟K不连续，不能作为" + required + "根二次确认");
        }
        public String getStatus() { return status; }
        public int getBarCount() { return barCount; }
        public LocalDateTime getEvaluatedAt() { return evaluatedAt; }
        public String getNote() { return note; }
        public boolean isConfirmed() { return "CONFIRMED".equals(status); }
    }
}
