package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityStatusHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** 记录主数据状态变化，并按历史日期给出保守的股票池准入结论。 */
@Slf4j
@Service
public class QuantSecurityStatusHistoryService {

    public static final int MIN_LISTING_CALENDAR_DAYS = 60;

    @Resource
    private QuantSecurityStatusHistoryDao historyDao;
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
        try {
            return historyDao.selectEffectiveRange(securityIds, startDate, endDate).stream()
                    .collect(Collectors.groupingBy(QuantSecurityStatusHistoryEntity::getSecurityId,
                            LinkedHashMap::new, Collectors.toList()));
        } catch (RuntimeException exception) {
            log.warn("读取证券历史状态失败，验证将降级为上市日期和行情推断: {}", exception.getMessage());
            return Collections.emptyMap();
        }
    }

    public Evaluation evaluate(QuantSecurityEntity security, QuantDailyQuoteEntity quote,
                               List<QuantSecurityStatusHistoryEntity> histories) {
        LocalDate date = quote == null ? null : quote.getTradeDate();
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
        if (marketRuleService.isSuspendedLike(quote)) return Evaluation.excluded("SUSPENDED", covered);
        return Evaluation.eligible(covered, effective == null ? "INFERRED_FROM_LISTING_AND_QUOTE" : "STATUS_HISTORY");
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

    private boolean isStOrDelistingName(String type, String name) {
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
}
