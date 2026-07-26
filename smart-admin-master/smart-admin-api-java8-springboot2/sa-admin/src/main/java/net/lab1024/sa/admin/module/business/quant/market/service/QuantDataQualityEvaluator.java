package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.constant.QuantDataQualityStatus;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 使用交易日历对单只标的的前复权日K进行确定性质量检查。 */
@Component
public class QuantDataQualityEvaluator {

    public QuantDataQualityEntity evaluate(QuantSecurityEntity security, List<QuantDailyQuoteEntity> sourceQuotes,
                                           List<LocalDate> sourceCalendar, int targetCount, String syncError) {
        List<QuantDailyQuoteEntity> quotes = sourceQuotes == null ? Collections.emptyList() : sourceQuotes;
        List<LocalDate> calendar = normalizedCalendar(sourceCalendar);
        QuantDataQualityEntity result = new QuantDataQualityEntity();
        result.setSecurityId(security.getSecurityId());
        result.setAdjustType("forward");
        result.setCalendarSource("LOCAL_DAILY_QUOTE");
        result.setCheckTime(LocalDateTime.now());

        Set<LocalDate> quoteDates = new HashSet<>();
        LocalDate earliest = null;
        LocalDate latest = null;
        int abnormalPrice = 0;
        int abnormalVolume = 0;
        for (QuantDailyQuoteEntity quote : quotes) {
            if (quote.getTradeDate() != null) {
                quoteDates.add(quote.getTradeDate());
                earliest = earliest == null || quote.getTradeDate().isBefore(earliest) ? quote.getTradeDate() : earliest;
                latest = latest == null || quote.getTradeDate().isAfter(latest) ? quote.getTradeDate() : latest;
            }
            if (invalidPrice(quote)) abnormalPrice++;
            if ((quote.getVolume() != null && quote.getVolume() < 0)
                    || (quote.getAmount() != null && quote.getAmount().signum() < 0)) abnormalVolume++;
        }
        result.setActualCount(quoteDates.size());
        result.setEarliestDate(earliest);
        result.setLatestDate(latest);
        result.setDuplicateCount(Math.max(0, quotes.size() - quoteDates.size()));
        result.setAbnormalPriceCount(abnormalPrice);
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
        } else if (abnormalPrice > 0 || abnormalVolume > 0 || result.getDuplicateCount() > 0) {
            result.setQualityStatus(QuantDataQualityStatus.PRICE_ANOMALY);
            if (abnormalPrice > 0) reasons.add("发现" + abnormalPrice + "根OHLC异常");
            if (abnormalVolume > 0) reasons.add("发现" + abnormalVolume + "根成交量或成交额异常");
            if (result.getDuplicateCount() > 0) reasons.add("发现" + result.getDuplicateCount() + "个重复交易日");
        } else if (expectedLatest != null && (latest == null || latest.isBefore(expectedLatest))) {
            result.setQualityStatus(QuantDataQualityStatus.MISSING_LATEST);
            reasons.add("缺少最新交易日" + expectedLatest + "的数据");
            if (missing > 0) reasons.add("共缺少" + missing + "个应有交易日");
        } else if (middleMissing > 0) {
            result.setQualityStatus(QuantDataQualityStatus.MIDDLE_GAP);
            reasons.add("历史区间存在" + middleMissing + "个中间缺口，最长连续缺口" + maxGap + "日");
        } else if (missing > 0 || quoteDates.size() < expectedCount) {
            result.setQualityStatus(QuantDataQualityStatus.INSUFFICIENT_HISTORY);
            reasons.add("应有" + expectedCount + "根，实际" + quoteDates.size() + "根");
        } else if (expectedDates.isEmpty()) {
            result.setQualityStatus(QuantDataQualityStatus.INSUFFICIENT_HISTORY);
            reasons.add("交易日历或本地日K为空，暂时无法判断完整性");
        } else {
            result.setQualityStatus(QuantDataQualityStatus.COMPLETE);
            reasons.add(security.getListingDate() != null && expectedDates.size() < targetCount
                    ? "已覆盖上市以来" + expectedDates.size() + "个交易日"
                    : "已覆盖最近" + expectedDates.size() + "个交易日");
        }
        result.setProblemReason(String.join("；", reasons));
        return result;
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

    private String truncate(String value, int length) {
        return value.length() <= length ? value : value.substring(0, length);
    }
}
