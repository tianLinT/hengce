package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.job.QuantLongTaskLimits;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantForwardBenchmarkDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityStatusHistoryService;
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
import java.util.stream.Collectors;

/** 回填正式候选在未来5/10/20个交易日的实际收益及可复现基准。 */
@Slf4j
@Service
public class QuantCandidateOutcomeService {

    private static final int MIN_INDUSTRY_SAMPLE = 3;
    private static final int OUTCOME_QUERY_BATCH_SIZE = 500;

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
    @Resource
    private QuantSecurityStatusHistoryService securityStatusHistoryService;

    public FillResult fillPending(int requestedLimit) {
        int limit = QuantLongTaskLimits.outcomeFillLimit(requestedLimit);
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
        pending = pending.stream()
                .filter(row -> row != null && row.getSecurityId() != null && row.getQuoteDate() != null
                        && row.getQuoteDate().isBefore(latestDate))
                .collect(Collectors.toList());
        if (pending.isEmpty()) return FillResult.empty("没有可回填的有效正式候选");
        List<LocalDate> tradingDates = normalizeTradingDates(tradeCalendarDao.selectTradingDates(), latestDate);
        if (tradingDates.isEmpty()) return FillResult.empty("交易日历不可用，未执行真实结果回填");
        Map<LocalDate, Integer> tradingIndexes = new LinkedHashMap<>();
        for (int i = 0; i < tradingDates.size(); i++) tradingIndexes.put(tradingDates.get(i), i);

        Set<Long> securityIds = new LinkedHashSet<>();
        LocalDate minDate = latestDate;
        for (QuantCandidateRankSnapshotEntity row : pending) {
            securityIds.add(row.getSecurityId());
            if (row.getQuoteDate().isBefore(minDate)) minDate = row.getQuoteDate();
        }
        List<Long> securityIdList = new ArrayList<>(securityIds);
        List<QuantDailyQuoteEntity> quotes = loadOutcomeQuotes(securityIdList, minDate, latestDate);
        Map<Long, NavigableMap<LocalDate, BigDecimal>> priceMap = buildPriceMap(quotes);
        Map<Long, QuantSecurityEntity> securityMap = loadSecurityMap(securityIdList);
        Map<Long, List<QuantSecurityStatusHistoryEntity>> statusHistories =
                securityStatusHistoryService.load(securityIdList, minDate, latestDate);
        if (statusHistories == null) statusHistories = Collections.emptyMap();
        Map<String, Benchmark> benchmarkCache = new LinkedHashMap<>();
        ForwardLabelAudit forwardLabelAudit = new ForwardLabelAudit();

        FillResult result = new FillResult();
        result.setScannedCount(pending.size());
        result.setLatestTradeDate(latestDate);
        for (QuantCandidateRankSnapshotEntity row : pending) {
            try {
                boolean changed = fillOne(row, tradingDates, tradingIndexes, priceMap, securityMap,
                        statusHistories, benchmarkCache, forwardLabelAudit, latestDate);
                if (changed) result.updatedCount++;
                if ("COMPLETE".equals(row.getOutcomeStatus())) result.completedCount++;
                else if ("PARTIAL".equals(row.getOutcomeStatus())) result.partialCount++;
                else result.pendingCount++;
            } catch (RuntimeException exception) {
                result.failedCount++;
                result.failureReasons.merge(classifyFailure(exception), 1, Integer::sum);
                log.warn("candidate outcome fill failed, snapshotId={}", row.getSnapshotId(), exception);
            }
        }
        result.setMessage("真实结果回填：扫描" + result.scannedCount + "条，更新" + result.updatedCount
                + "条，完整" + result.completedCount + "条，部分" + result.partialCount
                + "条，待成熟" + result.pendingCount + "条，失败" + result.failedCount
                + "条；停牌沿用最近价" + forwardLabelAudit.carriedForwardCount
                + "个标签，可靠退市零值核销" + forwardLabelAudit.writtenOffCount + "个标签"
                + (result.failureReasons.isEmpty() ? "" : "；失败原因" + result.failureReasons));
        result.setForwardPriceCarriedCount(forwardLabelAudit.carriedForwardCount);
        result.setDelistingWrittenOffCount(forwardLabelAudit.writtenOffCount);
        return result;
    }

    private String classifyFailure(RuntimeException exception) {
        String text = StringUtils.defaultString(exception == null ? null : exception.getMessage()).toLowerCase();
        if (text.contains("quote") || text.contains("行情") || text.contains("daily")) return "行情读取或标签计算";
        if (text.contains("security") || text.contains("证券") || text.contains("master")) return "证券主数据";
        if (text.contains("status") || text.contains("状态") || text.contains("delist")) return "历史状态";
        return "其他异常";
    }

    List<QuantDailyQuoteEntity> loadOutcomeQuotes(List<Long> securityIds, LocalDate startDate, LocalDate endDate) {
        if (securityIds == null || securityIds.isEmpty()) return Collections.emptyList();
        List<QuantDailyQuoteEntity> rows = new ArrayList<>();
        for (int from = 0; from < securityIds.size(); from += OUTCOME_QUERY_BATCH_SIZE) {
            int to = Math.min(securityIds.size(), from + OUTCOME_QUERY_BATCH_SIZE);
            try {
                List<QuantDailyQuoteEntity> batch = dailyQuoteDao.selectBySecurityIdsAndDateRange(
                        securityIds.subList(from, to), startDate, endDate, "forward");
                if (batch != null) rows.addAll(batch);
            } catch (RuntimeException exception) {
                log.warn("candidate outcome quote batch failed; partial quote samples are discarded", exception);
                return Collections.emptyList();
            }
        }
        return rows;
    }

    Map<Long, QuantSecurityEntity> loadSecurityMap(List<Long> securityIds) {
        if (securityIds == null || securityIds.isEmpty()) return Collections.emptyMap();
        List<QuantSecurityEntity> rows = new ArrayList<>();
        for (int from = 0; from < securityIds.size(); from += OUTCOME_QUERY_BATCH_SIZE) {
            int to = Math.min(securityIds.size(), from + OUTCOME_QUERY_BATCH_SIZE);
            try {
                List<QuantSecurityEntity> batch = securityDao.selectBatchIds(securityIds.subList(from, to));
                if (batch != null) rows.addAll(batch);
            } catch (RuntimeException exception) {
                log.warn("candidate outcome security batch failed; labels remain pending", exception);
                return Collections.emptyMap();
            }
        }
        return rows.stream().filter(item -> item != null && item.getSecurityId() != null)
                .collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, item -> item, (left, right) -> left));
    }

    /** 交易日历按唯一日期升序归一化，避免乱序或未来日期改变 T+n 索引。 */
    List<LocalDate> normalizeTradingDates(List<LocalDate> dates, LocalDate latestDate) {
        if (dates == null || dates.isEmpty() || latestDate == null) return Collections.emptyList();
        return dates.stream()
                .filter(date -> date != null && !date.isAfter(latestDate))
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    private boolean fillOne(QuantCandidateRankSnapshotEntity row, List<LocalDate> tradingDates,
                             Map<LocalDate, Integer> tradingIndexes,
                             Map<Long, NavigableMap<LocalDate, BigDecimal>> priceMap,
                             Map<Long, QuantSecurityEntity> securityMap,
                             Map<Long, List<QuantSecurityStatusHistoryEntity>> statusHistories,
                             Map<String, Benchmark> benchmarkCache, ForwardLabelAudit forwardLabelAudit,
                             LocalDate latestDate) {
        Integer startIndex = tradingIndexes.get(row.getQuoteDate());
        NavigableMap<LocalDate, BigDecimal> prices = priceMap.get(row.getSecurityId());
        BigDecimal startPrice = prices == null ? null : prices.get(row.getQuoteDate());
        if (startPrice == null) startPrice = row.getQuoteClose();
        if (row.getQuoteClose() == null && startPrice != null) {
            row.setQuoteClose(startPrice);
        }
        boolean changed = false;
        QuantSecurityEntity security = securityMap.get(row.getSecurityId());
        if (startIndex != null && positive(startPrice) && prices != null) {
            List<QuantSecurityStatusHistoryEntity> histories = statusHistories.get(row.getSecurityId());
            changed |= fillHorizon(row, 5, startIndex, tradingDates, latestDate, startPrice, prices,
                    security, histories, benchmarkCache, forwardLabelAudit);
            changed |= fillHorizon(row, 10, startIndex, tradingDates, latestDate, startPrice, prices,
                    security, histories, benchmarkCache, forwardLabelAudit);
            changed |= fillHorizon(row, 20, startIndex, tradingDates, latestDate, startPrice, prices,
                    security, histories, benchmarkCache, forwardLabelAudit);
        }
        String status = outcomeStatus(row);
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

    String outcomeStatus(QuantCandidateRankSnapshotEntity row) {
        boolean has5 = row.getForward5ReturnPct() != null;
        boolean has10 = row.getForward10ReturnPct() != null;
        boolean has20 = row.getForward20ReturnPct() != null;
        if (has5 && has10 && has20) return "COMPLETE";
        return has5 || has10 || has20 ? "PARTIAL" : "PENDING";
    }

    private boolean fillHorizon(QuantCandidateRankSnapshotEntity row, int horizon, int startIndex,
                                 List<LocalDate> tradingDates, LocalDate latestDate, BigDecimal startPrice,
                                 NavigableMap<LocalDate, BigDecimal> prices,
                                 QuantSecurityEntity security,
                                 List<QuantSecurityStatusHistoryEntity> statusHistories,
                                 Map<String, Benchmark> benchmarkCache,
                                 ForwardLabelAudit forwardLabelAudit) {
        if (returnValue(row, horizon) != null || startIndex + horizon >= tradingDates.size()) return false;
        LocalDate targetDate = tradingDates.get(startIndex + horizon);
        if (targetDate.isAfter(latestDate)) return false;
        if (security == null && !positive(prices.get(targetDate))) return false;
        QuantSecurityStatusHistoryService.ForwardPriceEvaluation forwardPrice =
                securityStatusHistoryService.evaluateForwardPrice(
                        security, row.getQuoteDate(), targetDate, prices, statusHistories);
        if (forwardPrice == null || !forwardPrice.isAvailable()) return false;
        BigDecimal actual = pct(forwardPrice.getPrice(), startPrice);
        Benchmark benchmark = benchmark(row.getQuoteDate(), targetDate, row.getIndustryName(), benchmarkCache);
        applyHorizon(row, horizon, targetDate, actual, benchmark);
        forwardLabelAudit.record(forwardPrice);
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

    Map<Long, NavigableMap<LocalDate, BigDecimal>> buildPriceMap(List<QuantDailyQuoteEntity> rows) {
        Map<Long, NavigableMap<LocalDate, QuantDailyQuoteEntity>> selected = new LinkedHashMap<>();
        for (QuantDailyQuoteEntity row : rows == null ? Collections.<QuantDailyQuoteEntity>emptyList() : rows) {
            if (row == null || row.getSecurityId() == null || row.getTradeDate() == null
                    || row.getClosePrice() == null) continue;
            NavigableMap<LocalDate, QuantDailyQuoteEntity> byDate = selected
                    .computeIfAbsent(row.getSecurityId(), key -> new TreeMap<>());
            QuantDailyQuoteEntity existing = byDate.get(row.getTradeDate());
            if (existing == null || compareQuoteFreshness(row, existing) > 0) {
                byDate.put(row.getTradeDate(), row);
            }
        }
        Map<Long, NavigableMap<LocalDate, BigDecimal>> result = new LinkedHashMap<>();
        selected.forEach((securityId, byDate) -> {
            NavigableMap<LocalDate, BigDecimal> prices = new TreeMap<>();
            byDate.forEach((date, quote) -> prices.put(date, quote.getClosePrice()));
            result.put(securityId, prices);
        });
        return result;
    }

    /** 重复行情按来源时间、更新时间、主键选择最新记录，避免依赖 DAO 返回顺序。 */
    private int compareQuoteFreshness(QuantDailyQuoteEntity left, QuantDailyQuoteEntity right) {
        int source = compareNullable(left.getSourceTimestamp(), right.getSourceTimestamp());
        if (source != 0) return source;
        int updated = compareNullable(left.getUpdateTime(), right.getUpdateTime());
        if (updated != 0) return updated;
        return compareNullable(left.getDailyQuoteId(), right.getDailyQuoteId());
    }

    private <T extends Comparable<? super T>> int compareNullable(T left, T right) {
        if (left == right) return 0;
        if (left == null) return -1;
        if (right == null) return 1;
        return left.compareTo(right);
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

    private static class ForwardLabelAudit {
        private int carriedForwardCount;
        private int writtenOffCount;

        private void record(QuantSecurityStatusHistoryService.ForwardPriceEvaluation evaluation) {
            if (evaluation.isCarriedForward()) carriedForwardCount++;
            if (evaluation.isWrittenOff()) writtenOffCount++;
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
        private int forwardPriceCarriedCount;
        private int delistingWrittenOffCount;
        private Map<String, Integer> failureReasons = new LinkedHashMap<>();
        private String message;

        static FillResult empty(String message) {
            FillResult result = new FillResult();
            result.setMessage(message);
            return result;
        }
    }
}
