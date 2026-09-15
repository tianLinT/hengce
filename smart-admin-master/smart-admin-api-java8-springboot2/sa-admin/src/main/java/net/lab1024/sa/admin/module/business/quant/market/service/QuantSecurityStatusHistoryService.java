package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityStatusHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusHistoryCoverageVO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;

/** 记录主数据状态变化，并按历史日期给出保守的股票池准入结论。 */
@Slf4j
@Service
public class QuantSecurityStatusHistoryService {

    public static final int MIN_LISTING_CALENDAR_DAYS = 60;
    private static final int COVERAGE_QUERY_BATCH_SIZE = 500;

    @Resource
    private QuantSecurityStatusHistoryDao historyDao;
    @Resource
    private QuantSecurityDao securityDao;
    private QuantMarketRuleService marketRuleService = new QuantMarketRuleService();

    @Transactional(rollbackFor = Exception.class)
    public void recordCurrentStatus(QuantSecurityEntity security, LocalDate observationDate,
                                    String source, boolean reliable) {
        if (security == null || security.getSecurityId() == null || observationDate == null) return;
        boolean listed = !Boolean.FALSE.equals(security.getListedFlag());
        boolean st = isStOrDelistingName(security.getSecurityType(), security.getSecurityName());
        QuantSecurityStatusHistoryEntity latest = historyDao.selectLatest(security.getSecurityId());
        if (latest != null && latest.getEffectiveStartDate() != null
                && latest.getEffectiveStartDate().equals(observationDate)) {
            apply(latest, security, listed, st, source, reliable);
            historyDao.updateById(latest);
            return;
        }
        boolean promoteReliableFromToday = latest != null && sameStatus(latest, listed, st)
                && reliable && !Boolean.TRUE.equals(latest.getReliableFlag())
                && latest.getEffectiveStartDate() != null
                && latest.getEffectiveStartDate().isBefore(observationDate);
        if (latest != null && sameStatus(latest, listed, st) && !promoteReliableFromToday) {
            latest.setSecurityName(security.getSecurityName());
            latest.setStatusSource(source);
            latest.setReliableFlag(Boolean.TRUE.equals(latest.getReliableFlag()) || reliable);
            latest.setUpdateTime(LocalDateTime.now());
            historyDao.updateById(latest);
            return;
        }
        if (latest != null && latest.getEffectiveStartDate() != null
                && latest.getEffectiveStartDate().isBefore(observationDate)) {
            historyDao.update(null, new LambdaUpdateWrapper<QuantSecurityStatusHistoryEntity>()
                    .eq(QuantSecurityStatusHistoryEntity::getStatusId, latest.getStatusId())
                    .set(QuantSecurityStatusHistoryEntity::getEffectiveEndDate, observationDate.minusDays(1))
                    .set(QuantSecurityStatusHistoryEntity::getUpdateTime, LocalDateTime.now()));
        }
        QuantSecurityStatusHistoryEntity entity = new QuantSecurityStatusHistoryEntity();
        entity.setSecurityId(security.getSecurityId());
        entity.setEffectiveStartDate(observationDate);
        apply(entity, security, listed, st, source, reliable);
        entity.setCreateTime(LocalDateTime.now());
        historyDao.insert(entity);
    }

    /** 保存交易所公开的终止上市或暂停上市生效日，不反推此前是否为ST。 */
    @Transactional(rollbackFor = Exception.class)
    public void recordExchangeExitStatus(QuantSecurityEntity security, LocalDate effectiveDate,
                                         String exitStatus) {
        if (security == null || security.getSecurityId() == null || effectiveDate == null
                || !"STOCK".equalsIgnoreCase(security.getSecurityType())
                || effectiveDate.isAfter(LocalDate.now())
                || security.getListingDate() != null && effectiveDate.isBefore(security.getListingDate())) {
            return;
        }
        String normalizedStatus = "SUSPENDED".equalsIgnoreCase(exitStatus) ? "SUSPENDED" : "DELISTED";
        QuantSecurityStatusHistoryEntity entity = new QuantSecurityStatusHistoryEntity();
        entity.setSecurityId(security.getSecurityId());
        entity.setEffectiveStartDate(effectiveDate);
        entity.setEffectiveEndDate(null);
        entity.setListedFlag(false);
        entity.setStFlag(false);
        entity.setSecurityName(security.getSecurityName());
        String exchange = resolveExchange(security);
        entity.setStatusSource(exchange + "_" + ("SUSPENDED".equals(normalizedStatus)
                ? "SUSPENSION_DATE" : "DELISTING_DATE"));
        entity.setReliableFlag(true);
        String exchangeName = "SSE".equals(exchange) ? "上交所" : "深交所";
        entity.setStatusNote(exchangeName + ("SUSPENDED".equals(normalizedStatus)
                ? "公开暂停上市日期；自该日起按不可交易处理，不推断此前ST状态"
                : "公开终止上市日期；自该日起按退市处理，不推断此前ST状态"));
        entity.setCreateTime(LocalDateTime.now());
        entity.setUpdateTime(LocalDateTime.now());
        historyDao.upsertHistoricalBatch(Collections.singletonList(entity));
    }

    private String resolveExchange(QuantSecurityEntity security) {
        String market = StringUtils.upperCase(StringUtils.trimToEmpty(security.getMarket()));
        String symbol = StringUtils.upperCase(StringUtils.trimToEmpty(security.getSymbol()));
        return "SH".equals(market) || StringUtils.endsWith(symbol, ".SH") ? "SSE" : "SZSE";
    }

    public Map<Long, List<QuantSecurityStatusHistoryEntity>> load(List<Long> securityIds,
                                                                  LocalDate startDate, LocalDate endDate) {
        if (securityIds == null || securityIds.isEmpty()) return Collections.emptyMap();
        List<QuantSecurityStatusHistoryEntity> rows = new ArrayList<>();
        for (int from = 0; from < securityIds.size(); from += COVERAGE_QUERY_BATCH_SIZE) {
            int to = Math.min(securityIds.size(), from + COVERAGE_QUERY_BATCH_SIZE);
            try {
                List<QuantSecurityStatusHistoryEntity> batch = historyDao.selectEffectiveRange(
                        securityIds.subList(from, to), startDate, endDate);
                if (batch != null) rows.addAll(batch);
            } catch (RuntimeException exception) {
                log.warn("读取证券历史状态第{}批失败，未读取标的将降级为上市日期和行情推断: {}",
                        from / COVERAGE_QUERY_BATCH_SIZE + 1, exception.getMessage());
                break;
            }
        }
        return rows.stream().filter(item -> item != null && item.getSecurityId() != null)
                .collect(Collectors.groupingBy(QuantSecurityStatusHistoryEntity::getSecurityId,
                        LinkedHashMap::new, Collectors.toList()));
    }

    public Evaluation evaluate(QuantSecurityEntity security, QuantDailyQuoteEntity quote,
                               List<QuantSecurityStatusHistoryEntity> histories) {
        LocalDate date = quote == null ? null : quote.getTradeDate();
        Evaluation status = evaluateStatus(security, date, histories);
        if (!status.isEligible()) return status;
        if (marketRuleService.isSuspendedLike(quote)) return Evaluation.excluded("SUSPENDED", status.isHistoryCovered());
        return status;
    }

    public QuantSecurityStatusHistoryCoverageVO coverage(LocalDate startDate, LocalDate endDate) {
        LocalDate end = endDate == null ? LocalDate.now().minusDays(1) : endDate;
        LocalDate start = startDate == null ? end.minusYears(4) : startDate;
        if (start.isAfter(end)) {
            LocalDate swap = start; start = end; end = swap;
        }
        List<QuantSecurityEntity> stocks;
        try {
            stocks = securityDao.selectList(new LambdaQueryWrapper<QuantSecurityEntity>()
                    .eq(QuantSecurityEntity::getSecurityType, "STOCK")
                    .eq(QuantSecurityEntity::getDeletedFlag, false));
        } catch (RuntimeException exception) {
            log.warn("读取证券主数据失败，历史状态覆盖诊断降级: {}", exception.getMessage());
            return coverageResult(start, end, 0, 0, 0, 0, 0,
                    "证券主数据读取失败，暂无法计算历史状态可靠覆盖");
        }
        if (stocks == null) stocks = Collections.emptyList();
        stocks = removeLegacyBseDuplicates(stocks);
        List<Long> ids = new ArrayList<>();
        for (QuantSecurityEntity stock : stocks) if (stock.getSecurityId() != null) ids.add(stock.getSecurityId());
        List<QuantSecurityStatusHistoryEntity> histories = new ArrayList<>();
        Set<Long> queriedIds = new HashSet<>();
        boolean historyQueryFailed = false;
        int queriedBatchCount = 0;
        int totalBatchCount = (ids.size() + COVERAGE_QUERY_BATCH_SIZE - 1) / COVERAGE_QUERY_BATCH_SIZE;
        for (int from = 0; from < ids.size(); from += COVERAGE_QUERY_BATCH_SIZE) {
            int to = Math.min(ids.size(), from + COVERAGE_QUERY_BATCH_SIZE);
            try {
                List<QuantSecurityStatusHistoryEntity> batch = historyDao.selectEffectiveRange(ids.subList(from, to), start, end);
                if (batch != null) histories.addAll(batch);
                queriedIds.addAll(ids.subList(from, to));
                queriedBatchCount++;
            } catch (RuntimeException exception) {
                historyQueryFailed = true;
                log.warn("读取证券历史状态覆盖失败，已返回部分诊断结果: {}", exception.getMessage());
                break;
            }
        }
        int reliableRecords = 0, inferredRecords = 0;
        LocalDate earliestReliableDate = null;
        Map<Long, List<QuantSecurityStatusHistoryEntity>> reliableBySecurity = new LinkedHashMap<>();
        for (QuantSecurityStatusHistoryEntity item : histories) {
            if (Boolean.TRUE.equals(item.getReliableFlag())) {
                reliableRecords++;
                if (item.getSecurityId() != null) {
                    reliableBySecurity.computeIfAbsent(item.getSecurityId(), key -> new ArrayList<>()).add(item);
                }
                if (item.getEffectiveStartDate() != null && (earliestReliableDate == null
                        || item.getEffectiveStartDate().isBefore(earliestReliableDate))) {
                    earliestReliableDate = item.getEffectiveStartDate();
                }
            } else {
                inferredRecords++;
            }
        }

        int requiredStocks = 0;
        int coveredStocks = 0;
        int partialCoveredStocks = 0;
        int missingStocks = 0;
        int notApplicableStocks = 0;
        int unqueriedStocks = 0;
        for (QuantSecurityEntity stock : stocks) {
            if (stock.getSecurityId() == null) continue;
            LocalDate requiredStart = stock.getListingDate() != null && stock.getListingDate().isAfter(start)
                    ? stock.getListingDate() : start;
            if (requiredStart.isAfter(end)) {
                notApplicableStocks++;
                continue;
            }
            requiredStocks++;
            if (historyQueryFailed && !queriedIds.contains(stock.getSecurityId())) {
                unqueriedStocks++;
                continue;
            }
            CoverageLevel coverageLevel = continuousCoverage(
                    reliableBySecurity.get(stock.getSecurityId()), requiredStart, end);
            if (coverageLevel == CoverageLevel.FULL) coveredStocks++;
            else if (coverageLevel == CoverageLevel.PARTIAL) partialCoveredStocks++;
            else missingStocks++;
        }
        int total = ids.size();
        QuantSecurityStatusHistoryCoverageVO result = new QuantSecurityStatusHistoryCoverageVO();
        result.setStartDate(start); result.setEndDate(end);
        result.setListedStockCount(total); result.setRequiredStockCount(requiredStocks);
        result.setCoveredStockCount(coveredStocks); result.setPartialCoveredStockCount(partialCoveredStocks);
        result.setMissingStockCount(missingStocks); result.setNotApplicableStockCount(notApplicableStocks);
        result.setUnqueriedStockCount(unqueriedStocks);
        result.setUncoveredStockCount(Math.max(0, requiredStocks - coveredStocks));
        result.setReliableRecordCount(reliableRecords); result.setInferredRecordCount(inferredRecords);
        result.setEarliestReliableDate(earliestReliableDate);
        result.setCoveragePct(coveragePct(coveredStocks, requiredStocks));
        result.setPartialResult(historyQueryFailed);
        result.setQueriedBatchCount(queriedBatchCount);
        result.setTotalBatchCount(totalBatchCount);
        result.setMessage(historyQueryFailed
                ? "历史状态读取未完成，当前为部分结果，完整连续覆盖率是保守下限；尚有" + unqueriedStocks + "只未完成诊断"
                : requiredStocks == 0
                ? "所选区间内没有需要验证历史状态的股票"
                : coveredStocks >= requiredStocks
                ? "需验证股票均已从上市日或查询起点连续覆盖到结束日"
                : "完整连续覆盖" + coveredStocks + "只，部分覆盖" + partialCoveredStocks
                + "只，完全缺失" + missingStocks + "只；部分和缺失区间仍按上市日期及行情保守推断");
        return result;
    }

    List<QuantSecurityEntity> removeLegacyBseDuplicates(List<QuantSecurityEntity> stocks) {
        if (stocks == null || stocks.isEmpty()) return Collections.emptyList();
        Set<String> canonicalBseCodes = stocks.stream()
                .filter(Objects::nonNull)
                .filter(item -> "BJ".equalsIgnoreCase(StringUtils.trimToEmpty(item.getMarket()))
                        || StringUtils.endsWithIgnoreCase(item.getSymbol(), ".BJ"))
                .map(QuantSecurityEntity::getCode)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
        return stocks.stream().filter(Objects::nonNull).filter(item -> !(
                        StringUtils.startsWith(StringUtils.trimToEmpty(item.getCode()), "92")
                                && ("SH".equalsIgnoreCase(StringUtils.trimToEmpty(item.getMarket()))
                                || StringUtils.endsWithIgnoreCase(item.getSymbol(), ".SH"))
                                && canonicalBseCodes.contains(item.getCode())))
                .collect(Collectors.toList());
    }

    /** 返回尚未从上市日或指定起点连续覆盖到结束日的股票，供历史回填安全续跑。 */
    public List<QuantSecurityEntity> filterNotFullyCovered(List<QuantSecurityEntity> stocks,
                                                            LocalDate startDate, LocalDate endDate) {
        if (stocks == null || stocks.isEmpty()) return Collections.emptyList();
        List<Long> ids = stocks.stream().filter(Objects::nonNull).map(QuantSecurityEntity::getSecurityId)
                .filter(Objects::nonNull).collect(Collectors.toList());
        Map<Long, List<QuantSecurityStatusHistoryEntity>> histories = load(ids, startDate, endDate);
        List<QuantSecurityEntity> result = new ArrayList<>();
        for (QuantSecurityEntity stock : stocks) {
            if (stock == null || stock.getSecurityId() == null) continue;
            LocalDate requiredStart = stock.getListingDate() != null && stock.getListingDate().isAfter(startDate)
                    ? stock.getListingDate() : startDate;
            if (requiredStart.isAfter(endDate)) continue;
            if (continuousCoverage(histories.get(stock.getSecurityId()), requiredStart, endDate)
                    != CoverageLevel.FULL) {
                result.add(stock);
            }
        }
        return result;
    }

    private CoverageLevel continuousCoverage(List<QuantSecurityStatusHistoryEntity> histories,
                                             LocalDate requiredStart, LocalDate requiredEnd) {
        if (histories == null || histories.isEmpty()) return CoverageLevel.MISSING;
        List<QuantSecurityStatusHistoryEntity> reliable = histories.stream()
                .filter(item -> item != null && Boolean.TRUE.equals(item.getReliableFlag())
                        && item.getEffectiveStartDate() != null)
                .sorted(Comparator.comparing(QuantSecurityStatusHistoryEntity::getEffectiveStartDate)
                        .thenComparing(item -> item.getEffectiveEndDate() == null
                                ? LocalDate.MAX : item.getEffectiveEndDate()))
                .collect(Collectors.toList());
        LocalDate nextRequiredDate = requiredStart;
        boolean hasOverlap = false;
        for (QuantSecurityStatusHistoryEntity item : reliable) {
            LocalDate segmentStart = item.getEffectiveStartDate();
            LocalDate segmentEnd = item.getEffectiveEndDate() == null ? requiredEnd : item.getEffectiveEndDate();
            if (segmentStart.isAfter(requiredEnd) || segmentEnd.isBefore(requiredStart)) continue;
            hasOverlap = true;
            if (segmentEnd.isBefore(nextRequiredDate)) continue;
            if (segmentStart.isAfter(nextRequiredDate)) continue;
            if (!segmentEnd.isBefore(requiredEnd)) return CoverageLevel.FULL;
            nextRequiredDate = segmentEnd.plusDays(1);
        }
        return hasOverlap ? CoverageLevel.PARTIAL : CoverageLevel.MISSING;
    }

    private BigDecimal coveragePct(int covered, int required) {
        return required == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(covered)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(required), 2, java.math.RoundingMode.HALF_UP);
    }

    private QuantSecurityStatusHistoryCoverageVO coverageResult(LocalDate start, LocalDate end,
                                                                  int total, int covered, int uncovered,
                                                                  int reliable, int inferred, String message) {
        QuantSecurityStatusHistoryCoverageVO result = new QuantSecurityStatusHistoryCoverageVO();
        result.setStartDate(start); result.setEndDate(end);
        result.setListedStockCount(total); result.setRequiredStockCount(total);
        result.setCoveredStockCount(covered); result.setPartialCoveredStockCount(0);
        result.setMissingStockCount(uncovered); result.setUncoveredStockCount(uncovered);
        result.setNotApplicableStockCount(0); result.setUnqueriedStockCount(0);
        result.setReliableRecordCount(reliable);
        result.setInferredRecordCount(inferred);
        result.setCoveragePct(coveragePct(covered, total));
        result.setPartialResult(false);
        result.setQueriedBatchCount(0);
        result.setTotalBatchCount(0);
        result.setMessage(message);
        return result;
    }

    private enum CoverageLevel {
        FULL,
        PARTIAL,
        MISSING
    }

    /** 仅判断某日的上市、新股、ST和退市状态，不把缺少当日日K等同于停牌。 */
    public Evaluation evaluateStatus(QuantSecurityEntity security, LocalDate date,
                                     List<QuantSecurityStatusHistoryEntity> histories) {
        if (security == null || date == null) return Evaluation.excluded("INVALID_SECURITY", false);
        if (security.getListingDate() != null) {
            if (date.isBefore(security.getListingDate())) return Evaluation.excluded("NOT_LISTED_YET", false);
            if ("STOCK".equalsIgnoreCase(security.getSecurityType())
                    && ChronoUnit.DAYS.between(security.getListingDate(), date) < MIN_LISTING_CALENDAR_DAYS) {
                return Evaluation.excluded("NEW_STOCK", false);
            }
        }
        QuantSecurityStatusHistoryEntity effective = effective(histories, date);
        boolean covered = effective != null && Boolean.TRUE.equals(effective.getReliableFlag());
        if (effective != null) {
            if (Boolean.FALSE.equals(effective.getListedFlag())) return Evaluation.excluded("NOT_LISTED", covered);
            if (Boolean.TRUE.equals(effective.getStFlag())) return Evaluation.excluded("ST_OR_DELISTING", covered);
        }
        return Evaluation.eligible(covered, effective == null ? "INFERRED_FROM_LISTING_AND_QUOTE" : "STATUS_HISTORY");
    }

    /**
     * 按统一的未来标签口径取得目标日估值：真实行情优先，可靠退市且无行情时按零值核销，
     * 其余缺行情场景沿用目标日前最近收盘价。
     */
    public ForwardPriceEvaluation evaluateForwardPrice(QuantSecurityEntity security,
                                                        LocalDate scoreDate,
                                                        LocalDate targetDate,
                                                        NavigableMap<LocalDate, BigDecimal> closingPrices,
                                                        List<QuantSecurityStatusHistoryEntity> histories) {
        if (scoreDate == null || targetDate == null || targetDate.isBefore(scoreDate)
                || closingPrices == null || closingPrices.isEmpty()) {
            return ForwardPriceEvaluation.unavailable();
        }
        BigDecimal exactPrice = closingPrices.get(targetDate);
        if (positive(exactPrice)) return ForwardPriceEvaluation.marketPrice(exactPrice);

        Evaluation targetStatus = evaluateStatus(security, targetDate, histories);
        if ("NOT_LISTED".equals(targetStatus.getCode()) && targetStatus.isHistoryCovered()) {
            return ForwardPriceEvaluation.writtenOff();
        }
        Map.Entry<LocalDate, BigDecimal> previous = exactPrice == null
                ? closingPrices.floorEntry(targetDate) : closingPrices.lowerEntry(targetDate);
        if (previous == null || previous.getKey().isBefore(scoreDate) || !positive(previous.getValue())) {
            return ForwardPriceEvaluation.unavailable();
        }
        return ForwardPriceEvaluation.carriedForward(previous.getValue(), previous.getKey());
    }

    private boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private QuantSecurityStatusHistoryEntity effective(List<QuantSecurityStatusHistoryEntity> histories, LocalDate date) {
        if (histories == null) return null;
        QuantSecurityStatusHistoryEntity result = null;
        for (QuantSecurityStatusHistoryEntity item : histories) {
            if (item.getEffectiveStartDate() == null || item.getEffectiveStartDate().isAfter(date)) continue;
            if (item.getEffectiveEndDate() != null && item.getEffectiveEndDate().isBefore(date)) continue;
            if (result == null || item.getEffectiveStartDate().isAfter(result.getEffectiveStartDate())) result = item;
        }
        return result;
    }

    private void apply(QuantSecurityStatusHistoryEntity target, QuantSecurityEntity security,
                       boolean listed, boolean st, String source, boolean reliable) {
        target.setListedFlag(listed);
        target.setStFlag(st);
        target.setSecurityName(security.getSecurityName());
        target.setStatusSource(StringUtils.defaultIfBlank(source, "MASTER_SYNC"));
        target.setReliableFlag(reliable);
        target.setStatusNote(st ? "名称命中ST/退市整理规则" : "主数据同步状态快照");
        target.setUpdateTime(LocalDateTime.now());
    }

    private boolean sameStatus(QuantSecurityStatusHistoryEntity latest, boolean listed, boolean st) {
        return Objects.equals(Boolean.TRUE.equals(latest.getListedFlag()), listed)
                && Objects.equals(Boolean.TRUE.equals(latest.getStFlag()), st);
    }

    public boolean isStOrDelistingName(String type, String name) {
        if (!"STOCK".equalsIgnoreCase(type) || StringUtils.isBlank(name)) return false;
        String normalized = name.trim().toUpperCase().replaceAll("\\s+", "");
        return normalized.matches("^(?:S|G)?\\*?ST.*") || normalized.startsWith("PT")
                || normalized.contains("退");
    }

    @Data
    public static class Evaluation {
        private boolean eligible;
        private boolean historyCovered;
        private String code;

        private static Evaluation eligible(boolean covered, String code) {
            Evaluation result = new Evaluation();
            result.eligible = true; result.historyCovered = covered; result.code = code;
            return result;
        }

        private static Evaluation excluded(String code, boolean covered) {
            Evaluation result = new Evaluation();
            result.eligible = false; result.historyCovered = covered; result.code = code;
            return result;
        }
    }

    @Data
    public static class ForwardPriceEvaluation {
        private boolean available;
        private BigDecimal price;
        private LocalDate priceDate;
        private boolean carriedForward;
        private boolean writtenOff;

        private static ForwardPriceEvaluation marketPrice(BigDecimal price) {
            ForwardPriceEvaluation result = new ForwardPriceEvaluation();
            result.available = true;
            result.price = price;
            return result;
        }

        private static ForwardPriceEvaluation carriedForward(BigDecimal price, LocalDate priceDate) {
            ForwardPriceEvaluation result = marketPrice(price);
            result.priceDate = priceDate;
            result.carriedForward = true;
            return result;
        }

        private static ForwardPriceEvaluation writtenOff() {
            ForwardPriceEvaluation result = marketPrice(BigDecimal.ZERO);
            result.writtenOff = true;
            return result;
        }

        private static ForwardPriceEvaluation unavailable() {
            return new ForwardPriceEvaluation();
        }
    }
}
