package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantForwardBenchmarkDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

/** 回填正式候选在未来5/10/20个交易日的实际收益及可复现基准。 */
@Slf4j
@Service
public class QuantCandidateOutcomeService {

    private static final int MIN_INDUSTRY_SAMPLE = 3;

    @Resource
    private QuantCandidateRankSnapshotDao snapshotDao;
    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;
    @Resource
    private QuantTradeCalendarDao tradeCalendarDao;
    @Resource
    private QuantDataQualityService dataQualityService;
    @Resource
    private QuantSecurityDao securityDao;

    public FillResult fillPending(int requestedLimit) {
        int limit = Math.max(100, Math.min(requestedLimit, 5000));
        LocalDate latestDate = dataQualityService.latestCompletedTradingDate();
        if (latestDate == null) return FillResult.empty("没有通过完整性检查的行情日，未执行真实结果回填");
        int stockUniverse = securityDao.countListedSecurities("STOCK");
        int stockQuoteCount = dailyQuoteDao.countQuotesOnDate(latestDate, "STOCK");
        double coverage = stockUniverse == 0 ? 0D : stockQuoteCount * 1D / stockUniverse;
        if (coverage < 0.90D) {
            return FillResult.empty("最近行情日" + latestDate + "的A股覆盖率仅"
                    + String.format(java.util.Locale.ROOT, "%.2f", coverage * 100D)
                    + "%，低于90%，暂停真实结果回填");
        }
        List<QuantCandidateRankSnapshotEntity> pending = snapshotDao.selectPendingOutcomes(latestDate, limit);
        if (pending == null || pending.isEmpty()) return FillResult.empty("没有待回填的正式候选");
        List<LocalDate> tradingDates = tradeCalendarDao.selectTradingDates();
        Map<LocalDate, Integer> tradingIndexes = new LinkedHashMap<>();
        for (int i = 0; i < tradingDates.size(); i++) tradingIndexes.put(tradingDates.get(i), i);

        Set<Long> securityIds = new LinkedHashSet<>();
        LocalDate minDate = latestDate;
        for (QuantCandidateRankSnapshotEntity row : pending) {
            securityIds.add(row.getSecurityId());
            if (row.getQuoteDate().isBefore(minDate)) minDate = row.getQuoteDate();
        }
        List<QuantDailyQuoteEntity> quotes = dailyQuoteDao.selectBySecurityIdsAndDateRange(
                new ArrayList<>(securityIds), minDate, latestDate, "forward");
        Map<Long, NavigableMap<LocalDate, BigDecimal>> priceMap = buildPriceMap(quotes);
        Map<String, Benchmark> benchmarkCache = new LinkedHashMap<>();

        FillResult result = new FillResult();
        result.setScannedCount(pending.size());
        result.setLatestTradeDate(latestDate);
        for (QuantCandidateRankSnapshotEntity row : pending) {
            try {
                boolean changed = fillOne(row, tradingDates, tradingIndexes, priceMap, benchmarkCache, latestDate);
                if (changed) result.updatedCount++;
                if ("COMPLETE".equals(row.getOutcomeStatus())) result.completedCount++;
                else if ("PARTIAL".equals(row.getOutcomeStatus())) result.partialCount++;
                else result.pendingCount++;
            } catch (RuntimeException exception) {
                result.failedCount++;
                log.warn("candidate outcome fill failed, snapshotId={}", row.getSnapshotId(), exception);
            }
        }
        result.setMessage("真实结果回填：扫描" + result.scannedCount + "条，更新" + result.updatedCount
                + "条，完整" + result.completedCount + "条，部分" + result.partialCount
                + "条，待成熟" + result.pendingCount + "条，失败" + result.failedCount + "条");
        return result;
    }

    private boolean fillOne(QuantCandidateRankSnapshotEntity row, List<LocalDate> tradingDates,
                            Map<LocalDate, Integer> tradingIndexes,
                            Map<Long, NavigableMap<LocalDate, BigDecimal>> priceMap,
                            Map<String, Benchmark> benchmarkCache, LocalDate latestDate) {
        Integer startIndex = tradingIndexes.get(row.getQuoteDate());
        NavigableMap<LocalDate, BigDecimal> prices = priceMap.get(row.getSecurityId());
        BigDecimal startPrice = prices == null ? null : prices.get(row.getQuoteDate());
        if (startPrice == null) startPrice = row.getQuoteClose();
        if (row.getQuoteClose() == null && startPrice != null) {
            row.setQuoteClose(startPrice);
        }
        boolean changed = false;
        if (startIndex != null && positive(startPrice) && prices != null) {
            changed |= fillHorizon(row, 5, startIndex, tradingDates, latestDate, startPrice, prices, benchmarkCache);
            changed |= fillHorizon(row, 10, startIndex, tradingDates, latestDate, startPrice, prices, benchmarkCache);
            changed |= fillHorizon(row, 20, startIndex, tradingDates, latestDate, startPrice, prices, benchmarkCache);
        }
        String status = row.getForward20ReturnPct() != null ? "COMPLETE"
                : (row.getForward5ReturnPct() != null || row.getForward10ReturnPct() != null ? "PARTIAL" : "PENDING");
        if (!status.equals(row.getOutcomeStatus())) {
            row.setOutcomeStatus(status);
            changed = true;
        }
        if (changed) {
            row.setOutcomeUpdateTime(LocalDateTime.now());
            snapshotDao.updateById(row);
        }
        return changed;
    }

    private boolean fillHorizon(QuantCandidateRankSnapshotEntity row, int horizon, int startIndex,
                                List<LocalDate> tradingDates, LocalDate latestDate, BigDecimal startPrice,
                                NavigableMap<LocalDate, BigDecimal> prices,
                                Map<String, Benchmark> benchmarkCache) {
        if (returnValue(row, horizon) != null || startIndex + horizon >= tradingDates.size()) return false;
        LocalDate targetDate = tradingDates.get(startIndex + horizon);
        if (targetDate.isAfter(latestDate)) return false;
        Map.Entry<LocalDate, BigDecimal> end = prices.floorEntry(targetDate);
        if (end == null || end.getKey().isBefore(row.getQuoteDate()) || !positive(end.getValue())) return false;
        BigDecimal actual = pct(end.getValue(), startPrice);
        Benchmark benchmark = benchmark(row.getQuoteDate(), targetDate, row.getIndustryName(), benchmarkCache);
        applyHorizon(row, horizon, targetDate, actual, benchmark);
        return true;
    }

    private Benchmark benchmark(LocalDate startDate, LocalDate endDate, String industryName,
                                Map<String, Benchmark> cache) {
        String normalizedIndustry = StringUtils.trimToNull(industryName);
        String key = startDate + "|" + endDate + "|" + StringUtils.defaultString(normalizedIndustry, "MARKET");
        Benchmark cached = cache.get(key);
        if (cached != null) return cached;
        if (normalizedIndustry != null && !"行业待补充".equals(normalizedIndustry)) {
            try {
                QuantForwardBenchmarkDTO industry = dailyQuoteDao.selectForwardBenchmark(
                        startDate, endDate, normalizedIndustry);
                if (industry != null && industry.getReturnPct() != null
                        && value(industry.getSampleCount()) >= MIN_INDUSTRY_SAMPLE) {
                    Benchmark result = new Benchmark(industry.getReturnPct(), "INDUSTRY", industry.getSampleCount());
                    cache.put(key, result);
                    return result;
                }
            } catch (RuntimeException exception) {
                log.warn("industry benchmark unavailable, degraded to market: {} {}~{}",
                        normalizedIndustry, startDate, endDate);
            }
        }
        String marketKey = startDate + "|" + endDate + "|MARKET";
        Benchmark market = cache.get(marketKey);
        if (market == null) {
            QuantForwardBenchmarkDTO value = dailyQuoteDao.selectForwardBenchmark(startDate, endDate, null);
            market = value == null || value.getReturnPct() == null
                    ? new Benchmark(null, "UNAVAILABLE", 0)
                    : new Benchmark(value.getReturnPct(), "MARKET", value(value.getSampleCount()));
            cache.put(marketKey, market);
        }
        cache.put(key, market);
        return market;
    }

    private void applyHorizon(QuantCandidateRankSnapshotEntity row, int horizon, LocalDate targetDate,
                              BigDecimal actual, Benchmark benchmark) {
        BigDecimal benchmarkPct = benchmark.returnPct == null ? null : benchmark.returnPct.setScale(6, RoundingMode.HALF_UP);
        BigDecimal excess = benchmarkPct == null ? null : actual.subtract(benchmarkPct).setScale(6, RoundingMode.HALF_UP);
        if (horizon == 5) {
            row.setForward5TradeDate(targetDate); row.setForward5ReturnPct(actual);
            row.setForward5BenchmarkPct(benchmarkPct); row.setForward5ExcessPct(excess);
            row.setForward5BenchmarkType(benchmark.type);
        } else if (horizon == 10) {
            row.setForward10TradeDate(targetDate); row.setForward10ReturnPct(actual);
            row.setForward10BenchmarkPct(benchmarkPct); row.setForward10ExcessPct(excess);
            row.setForward10BenchmarkType(benchmark.type);
        } else {
            row.setForward20TradeDate(targetDate); row.setForward20ReturnPct(actual);
            row.setForward20BenchmarkPct(benchmarkPct); row.setForward20ExcessPct(excess);
            row.setForward20BenchmarkType(benchmark.type);
        }
    }

    private BigDecimal returnValue(QuantCandidateRankSnapshotEntity row, int horizon) {
        if (horizon == 5) return row.getForward5ReturnPct();
        if (horizon == 10) return row.getForward10ReturnPct();
        return row.getForward20ReturnPct();
    }

    private Map<Long, NavigableMap<LocalDate, BigDecimal>> buildPriceMap(List<QuantDailyQuoteEntity> rows) {
        Map<Long, NavigableMap<LocalDate, BigDecimal>> result = new LinkedHashMap<>();
        for (QuantDailyQuoteEntity row : rows == null ? Collections.<QuantDailyQuoteEntity>emptyList() : rows) {
            if (row.getSecurityId() == null || row.getTradeDate() == null || row.getClosePrice() == null) continue;
            result.computeIfAbsent(row.getSecurityId(), key -> new TreeMap<>())
                    .put(row.getTradeDate(), row.getClosePrice());
        }
        return result;
    }

    private BigDecimal pct(BigDecimal end, BigDecimal start) {
        return end.divide(start, 12, RoundingMode.HALF_UP).subtract(BigDecimal.ONE)
                .multiply(new BigDecimal("100")).setScale(6, RoundingMode.HALF_UP);
    }

    private boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private int value(Integer number) {
        return number == null ? 0 : number;
    }

    private static class Benchmark {
        private final BigDecimal returnPct;
        private final String type;
        @SuppressWarnings("unused")
        private final int sampleCount;

        private Benchmark(BigDecimal returnPct, String type, int sampleCount) {
            this.returnPct = returnPct;
            this.type = type;
            this.sampleCount = sampleCount;
        }
    }

    @Data
    public static class FillResult {
        private LocalDate latestTradeDate;
        private int scannedCount;
        private int updatedCount;
        private int completedCount;
        private int partialCount;
        private int pendingCount;
        private int failedCount;
        private String message;

        static FillResult empty(String message) {
            FillResult result = new FillResult();
            result.setMessage(message);
            return result;
        }
    }
}
