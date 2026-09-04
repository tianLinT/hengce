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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.ArrayList;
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
        List<Long> ids = new ArrayList<>();
        for (QuantSecurityEntity stock : stocks) if (stock.getSecurityId() != null) ids.add(stock.getSecurityId());
        List<QuantSecurityStatusHistoryEntity> histories = new ArrayList<>();
        boolean historyQueryFailed = false;
        int queriedBatchCount = 0;
        int totalBatchCount = (ids.size() + COVERAGE_QUERY_BATCH_SIZE - 1) / COVERAGE_QUERY_BATCH_SIZE;
        for (int from = 0; from < ids.size(); from += COVERAGE_QUERY_BATCH_SIZE) {
            int to = Math.min(ids.size(), from + COVERAGE_QUERY_BATCH_SIZE);
            try {
                List<QuantSecurityStatusHistoryEntity> batch = historyDao.selectEffectiveRange(ids.subList(from, to), start, end);
                if (batch != null) histories.addAll(batch);
                queriedBatchCount++;
            } catch (RuntimeException exception) {
                historyQueryFailed = true;
                log.warn("读取证券历史状态覆盖失败，已返回部分诊断结果: {}", exception.getMessage());
                break;
            }
        }
        int reliableRecords = 0, inferredRecords = 0, coveredStocks = 0;
        Map<Long, Boolean> covered = new LinkedHashMap<>();
        for (QuantSecurityStatusHistoryEntity item : histories) {
            if (Boolean.TRUE.equals(item.getReliableFlag())) {
                reliableRecords++;
                covered.put(item.getSecurityId(), true);
            } else {
                inferredRecords++;
            }
        }
        coveredStocks = covered.size();
        int total = ids.size();
        QuantSecurityStatusHistoryCoverageVO result = new QuantSecurityStatusHistoryCoverageVO();
        result.setStartDate(start); result.setEndDate(end);
        result.setListedStockCount(total); result.setCoveredStockCount(coveredStocks);
        result.setUncoveredStockCount(Math.max(0, total - coveredStocks));
        result.setReliableRecordCount(reliableRecords); result.setInferredRecordCount(inferredRecords);
        result.setCoveragePct(total == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(coveredStocks)
                .multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 2, java.math.RoundingMode.HALF_UP));
        result.setPartialResult(historyQueryFailed);
        result.setQueriedBatchCount(queriedBatchCount);
        result.setTotalBatchCount(totalBatchCount);
        result.setMessage(historyQueryFailed
                ? "历史状态读取未完成，当前覆盖率为部分结果；未读取标的仍按上市日期和行情推断"
                : coveredStocks >= total
                ? "当前在市股票均有区间内可靠历史状态记录"
                : "未覆盖标的在历史验证中仍按上市日期和行情推断，不能视为可靠ST/退市历史");
        return result;
    }

    private QuantSecurityStatusHistoryCoverageVO coverageResult(LocalDate start, LocalDate end,
                                                                  int total, int covered, int uncovered,
                                                                  int reliable, int inferred, String message) {
        QuantSecurityStatusHistoryCoverageVO result = new QuantSecurityStatusHistoryCoverageVO();
        result.setStartDate(start); result.setEndDate(end);
        result.setListedStockCount(total); result.setCoveredStockCount(covered);
        result.setUncoveredStockCount(uncovered); result.setReliableRecordCount(reliable);
        result.setInferredRecordCount(inferred);
        result.setCoveragePct(total == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(covered)
                .multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 2, java.math.RoundingMode.HALF_UP));
        result.setPartialResult(false);
        result.setQueriedBatchCount(0);
        result.setTotalBatchCount(0);
        result.setMessage(message);
        return result;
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
        String normalized = name.trim().toUpperCase();
        return normalized.startsWith("ST") || normalized.startsWith("*ST")
                || normalized.startsWith("S*ST") || normalized.contains("退");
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
