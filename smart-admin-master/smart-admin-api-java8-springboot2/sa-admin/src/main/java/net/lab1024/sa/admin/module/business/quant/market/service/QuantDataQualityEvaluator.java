package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.constant.QuantDataQualityStatus;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 使用交易日历对单只标的的前复权日K进行确定性质量检查。 */
@Component
public class QuantDataQualityEvaluator {

    /**
     * A股普通/创业/科创/北交所的常规涨跌幅约束最高到30%，这里用35%作为保守缓冲。
     * 超过该阈值不直接判定行情一定错误，但足以标记为疑似未复权、复权断点或上游字段错位。
     */
    private static final BigDecimal ADJUST_JUMP_THRESHOLD = new BigDecimal("0.35");
    private static final int NEW_LISTING_GRACE_DAYS = 5;

    public QuantDataQualityEntity evaluate(QuantSecurityEntity security, List<QuantDailyQuoteEntity> sourceQuotes,
                                           List<LocalDate> sourceCalendar, int targetCount, String syncError) {
        List<QuantDailyQuoteEntity> quotes = sortedQuotes(sourceQuotes);
        List<LocalDate> calendar = normalizedCalendar(sourceCalendar);
        QuantDataQualityEntity result = new QuantDataQualityEntity();
        result.setSecurityId(security.getSecurityId());
        result.setAdjustType("forward");
        result.setCalendarSource(calendar.isEmpty() ? "NO_TRADING_CALENDAR" : "LOCAL_DAILY_QUOTE");
        result.setCheckTime(LocalDateTime.now());

        Map<LocalDate, Integer> dateOccurrences = new HashMap<>();
        Set<LocalDate> quoteDates = new HashSet<>();
        LocalDate earliest = null;
        LocalDate latest = null;
        int abnormalPrice = 0;
        int abnormalVolume = 0;
        int adjustAnomaly = 0;
        BigDecimal previousClose = null;
        int validTradeDayIndex = 0;
        for (QuantDailyQuoteEntity quote : quotes) {
            LocalDate tradeDate = quote.getTradeDate();
            if (tradeDate != null) {
                quoteDates.add(tradeDate);
                dateOccurrences.put(tradeDate, dateOccurrences.getOrDefault(tradeDate, 0) + 1);
                earliest = earliest == null || tradeDate.isBefore(earliest) ? tradeDate : earliest;
                latest = latest == null || tradeDate.isAfter(latest) ? tradeDate : latest;
                validTradeDayIndex++;
            }
            boolean priceInvalid = invalidPrice(quote);
            if (priceInvalid) abnormalPrice++;
            if (invalidVolume(quote)) abnormalVolume++;
            if (!priceInvalid && isAdjustAnomaly(security, quote, previousClose, validTradeDayIndex)) {
                adjustAnomaly++;
            }
            if (!priceInvalid && quote.getClosePrice() != null && quote.getClosePrice().signum() > 0) {
                previousClose = quote.getClosePrice();
            }
        }
        int duplicateCount = dateOccurrences.values().stream().mapToInt(count -> Math.max(0, count - 1)).sum();
        result.setActualCount(quoteDates.size());
        result.setEarliestDate(earliest);
        result.setLatestDate(latest);
        result.setDuplicateCount(duplicateCount);
        result.setAbnormalPriceCount(abnormalPrice + adjustAnomaly);
        result.setAbnormalVolumeCount(abnormalVolume);

        List<LocalDate> expectedDates = expectedDates(calendar, security.getListingDate(), targetCount);
        LocalDate expectedLatest = expectedDates.isEmpty() ? null : expectedDates.get(expectedDates.size() - 1);
        int expectedCount = expectedDates.size();
        int calendarShortfall = 0;
        if (!calendar.isEmpty() && calendar.size() < targetCount
                && (security.getListingDate() == null || security.getListingDate().isBefore(calendar.get(0)))) {
            expectedCount = targetCount;
            calendarShortfall = targetCount - calendar.size();
        }
        result.setExpectedCount(expectedCount);
        result.setExpectedLatestDate(expectedLatest);
        int missing = calendarShortfall;
        int middleMissing = 0;
        int maxGap = 0;
        int currentGap = 0;
        for (LocalDate date : expectedDates) {
            if (!quoteDates.contains(date)) {
                missing++;
                currentGap++;
                maxGap = Math.max(maxGap, currentGap);
                if (earliest != null && latest != null && date.isAfter(earliest) && date.isBefore(latest)) middleMissing++;
            } else {
                currentGap = 0;
            }
        }
        result.setMissingCount(missing);
        result.setMaxContinuousGap(maxGap);

        List<String> reasons = new ArrayList<>();
        if (syncError != null && !syncError.trim().isEmpty()) {
            result.setQualityStatus(QuantDataQualityStatus.SYNC_FAILED);
            reasons.add("同步失败：" + truncate(syncError, 400));
        } else if (calendar.isEmpty()) {
            result.setQualityStatus(QuantDataQualityStatus.NO_TRADING_CALENDAR);
            reasons.add("交易日历为空，无法判断缺K和最新交易日");
        } else if (duplicateCount > 0 || abnormalPrice > 0 || abnormalVolume > 0 || adjustAnomaly > 0) {
            result.setQualityStatus(primaryAnomalyStatus(duplicateCount, abnormalPrice, abnormalVolume, adjustAnomaly));
            if (duplicateCount > 0) reasons.add("发现" + duplicateCount + "条重复交易日K线");
            if (abnormalPrice > 0) reasons.add("发现" + abnormalPrice + "根OHLC价格字段异常");
            if (abnormalVolume > 0) reasons.add("发现" + abnormalVolume + "根成交量或成交额异常");
            if (adjustAnomaly > 0) reasons.add("发现" + adjustAnomaly + "处疑似复权断点或异常跳变");
        } else if (expectedLatest != null && (latest == null || latest.isBefore(expectedLatest))) {
            result.setQualityStatus(QuantDataQualityStatus.MISSING_LATEST);
            reasons.add("缺少最新交易日" + expectedLatest + "的数据");
            if (missing > 0) reasons.add("共缺少" + missing + "个应有交易日");
        } else if (middleMissing > 0 && quoteDates.size() < expectedCount) {
            result.setQualityStatus(QuantDataQualityStatus.MIDDLE_GAP);
            reasons.add("历史区间存在" + middleMissing + "个中间缺口，最长连续缺口" + maxGap + "日");
        } else if (missing > 0 || quoteDates.size() < expectedCount) {
            if (quoteDates.size() >= expectedCount) {
                result.setQualityStatus(QuantDataQualityStatus.COMPLETE);
                reasons.add("已覆盖至少" + expectedCount + "根有效交易K线；近期市场交易日内有"
                        + missing + "个无成交日（含停牌），不视为行情丢失");
            } else {
                result.setQualityStatus(QuantDataQualityStatus.INSUFFICIENT_HISTORY);
                reasons.add("应有" + expectedCount + "根，实际" + quoteDates.size() + "根");
            }
        } else {
            result.setQualityStatus(QuantDataQualityStatus.COMPLETE);
            reasons.add(security.getListingDate() != null && expectedDates.size() < targetCount
                    ? "已覆盖上市以来" + expectedDates.size() + "个交易日"
                    : "已覆盖最近" + expectedDates.size() + "个交易日");
        }
        result.setProblemReason(String.join("；", reasons));
        return result;
    }

    private List<QuantDailyQuoteEntity> sortedQuotes(List<QuantDailyQuoteEntity> source) {
        if (source == null || source.isEmpty()) return Collections.emptyList();
        List<QuantDailyQuoteEntity> result = new ArrayList<>(source);
        result.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate, Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    private String primaryAnomalyStatus(int duplicateCount, int abnormalPrice, int abnormalVolume, int adjustAnomaly) {
        if (abnormalPrice > 0) return QuantDataQualityStatus.PRICE_ANOMALY;
        if (adjustAnomaly > 0) return QuantDataQualityStatus.ADJUST_ANOMALY;
        if (abnormalVolume > 0) return QuantDataQualityStatus.VOLUME_ANOMALY;
        if (duplicateCount > 0) return QuantDataQualityStatus.DUPLICATE_KLINE;
        return QuantDataQualityStatus.PRICE_ANOMALY;
    }

    private List<LocalDate> normalizedCalendar(List<LocalDate> source) {
        if (source == null || source.isEmpty()) return Collections.emptyList();
        List<LocalDate> result = new ArrayList<>(new LinkedHashSet<>(source));
        result.removeIf(item -> item == null);
        Collections.sort(result);
        return result;
    }

    private List<LocalDate> expectedDates(List<LocalDate> calendar, LocalDate listingDate, int targetCount) {
        if (calendar.isEmpty()) return Collections.emptyList();
        int start = Math.max(0, calendar.size() - Math.max(1, targetCount));
        if (listingDate != null) {
            while (start < calendar.size() && calendar.get(start).isBefore(listingDate)) start++;
        }
        return new ArrayList<>(calendar.subList(start, calendar.size()));
    }

    private boolean invalidPrice(QuantDailyQuoteEntity quote) {
        if (quote.getTradeDate() == null) return true;
        BigDecimal open = quote.getOpenPrice();
        BigDecimal high = quote.getHighPrice();
        BigDecimal low = quote.getLowPrice();
        BigDecimal close = quote.getClosePrice();
        if (open == null || high == null || low == null || close == null) return true;
        if (open.signum() <= 0 || high.signum() <= 0 || low.signum() <= 0 || close.signum() <= 0) return true;
        BigDecimal maxBody = open.max(close);
        BigDecimal minBody = open.min(close);
        return high.compareTo(maxBody) < 0 || low.compareTo(minBody) > 0 || high.compareTo(low) < 0;
    }

    private boolean invalidVolume(QuantDailyQuoteEntity quote) {
        return (quote.getVolume() != null && quote.getVolume() < 0)
                || (quote.getAmount() != null && quote.getAmount().signum() < 0)
                || (quote.getVolume() != null && quote.getVolume() == 0 && quote.getAmount() != null && quote.getAmount().signum() > 0);
    }

    private boolean isAdjustAnomaly(QuantSecurityEntity security, QuantDailyQuoteEntity quote,
                                    BigDecimal previousClose, int validTradeDayIndex) {
        if (previousClose == null || previousClose.signum() <= 0 || validTradeDayIndex <= NEW_LISTING_GRACE_DAYS) return false;
        if (security.getListingDate() != null && quote.getTradeDate() != null
                && quote.getTradeDate().isBefore(security.getListingDate().plusDays(20))) return false;
        BigDecimal upstreamPrevClose = quote.getPrevClose();
        if (upstreamPrevClose != null && upstreamPrevClose.signum() > 0
                && changeRatio(upstreamPrevClose, previousClose).compareTo(ADJUST_JUMP_THRESHOLD) > 0) {
            return true;
        }
        BigDecimal reference = upstreamPrevClose != null && upstreamPrevClose.signum() > 0 ? upstreamPrevClose : previousClose;
        BigDecimal maxGap = changeRatio(quote.getOpenPrice(), reference).max(changeRatio(quote.getClosePrice(), reference));
        return maxGap.compareTo(ADJUST_JUMP_THRESHOLD) > 0;
    }

    private BigDecimal changeRatio(BigDecimal value, BigDecimal base) {
        if (value == null || base == null || base.signum() <= 0) return BigDecimal.ZERO;
        return value.subtract(base).abs().divide(base, 6, RoundingMode.HALF_UP);
    }

    private String truncate(String value, int length) {
        return value.length() <= length ? value : value.substring(0, length);
    }
}
