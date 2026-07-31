package net.lab1024.sa.admin.module.business.quant.intraday.service;

import java.time.LocalDateTime;
import java.time.LocalTime;

/** A股交易时段状态及连续竞价判断。 */
public final class QuantMarketSession {

    private QuantMarketSession() {
    }

    public static boolean isContinuousTrading(String status) {
        return "TRADING".equals(status) || "TRADING_AM".equals(status) || "TRADING_PM".equals(status);
    }

    public static boolean isAuctionOrPreOpen(String status) {
        return "AUCTION_CANCELABLE".equals(status) || "AUCTION_LOCKED".equals(status)
                || "PRE_OPEN_WAIT".equals(status) || "PRE_OPEN".equals(status);
    }

    public static String resolve(LocalDateTime value, boolean tradingDay) {
        if (!tradingDay) return "CLOSED";
        LocalTime time = value.toLocalTime();
        if (time.isBefore(LocalTime.of(9, 15))) return "PRE_OPEN";
        if (time.isBefore(LocalTime.of(9, 20))) return "AUCTION_CANCELABLE";
        if (time.isBefore(LocalTime.of(9, 25))) return "AUCTION_LOCKED";
        if (time.isBefore(LocalTime.of(9, 30))) return "PRE_OPEN_WAIT";
        if (!time.isAfter(LocalTime.of(11, 30))) return "TRADING_AM";
        if (time.isBefore(LocalTime.of(13, 0))) return "LUNCH_BREAK";
        if (!time.isAfter(LocalTime.of(15, 0))) return "TRADING_PM";
        return "CLOSED";
    }
}
