package net.lab1024.sa.admin.module.business.quant.monitor.service;

import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantDataHealthSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantDataHealthSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantMonitorOverviewVO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 数据健康每日快照服务。 */
@Service
public class QuantDataHealthSnapshotService {

    private static final List<String> ORDERED_TYPES = java.util.Arrays.asList("ALL", "STOCK", "ETF", "CONVERTIBLE_BOND", "INDEX");

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private QuantDataHealthSnapshotDao snapshotDao;

    @Transactional(rollbackFor = Exception.class)
    public String snapshotToday() {
        List<QuantMonitorOverviewVO.DataHealthType> current = currentTypeHealth();
        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();
        int saved = 0;
        for (QuantMonitorOverviewVO.DataHealthType item : current) {
            QuantDataHealthSnapshotEntity entity = toEntity(today, now, item);
            saved += snapshotDao.upsert(entity);
        }
        QuantMonitorOverviewVO.DataHealthType all = current.stream()
                .filter(item -> "ALL".equals(item.getSecurityType()))
                .findFirst().orElse(null);
        String summary = all == null ? "数据健康快照已保存" : "数据健康快照已保存：完整率" + all.getCompleteRatioPct()
                + "%（完整" + all.getCompleteCount() + "/" + all.getTotalCount() + "）";
        return summary + "，写入" + saved + "条类型快照";
    }

    public List<QuantMonitorOverviewVO.DataHealthType> currentTypeHealth() {
        List<QuantMonitorOverviewVO.DataHealthType> rows = queryCurrentByType();
        Map<String, QuantMonitorOverviewVO.DataHealthType> map = new LinkedHashMap<>();
        QuantMonitorOverviewVO.DataHealthType all = new QuantMonitorOverviewVO.DataHealthType();
        all.setSecurityType("ALL");
        all.setSecurityTypeLabel("全部");
        for (QuantMonitorOverviewVO.DataHealthType row : rows) {
            normalize(row);
            map.put(row.getSecurityType(), row);
            accumulate(all, row);
        }
        finalizeRatio(all);
        map.put("ALL", all);
        List<QuantMonitorOverviewVO.DataHealthType> ordered = new ArrayList<>();
        for (String type : ORDERED_TYPES) {
            QuantMonitorOverviewVO.DataHealthType item = map.get(type);
            if (item != null) ordered.add(item);
        }
        return ordered;
    }

    public List<QuantMonitorOverviewVO.DataHealthTrend> recentTrends(int days) {
        LocalDate from = LocalDate.now().minusDays(Math.max(1, days) - 1L);
        try {
            return snapshotDao.selectSince(from).stream().map(this::toTrend).collect(Collectors.toList());
        } catch (DataAccessException exception) {
            return new ArrayList<>();
        }
    }

    private List<QuantMonitorOverviewVO.DataHealthType> queryCurrentByType() {
        String sql = "SELECT s.security_type AS security_type, COUNT(1) AS total_count, " +
                "SUM(CASE WHEN q.quality_id IS NOT NULL THEN 1 ELSE 0 END) AS checked_count, " +
                "SUM(CASE WHEN q.quality_status = 'COMPLETE' THEN 1 ELSE 0 END) AS complete_count, " +
                "SUM(CASE WHEN q.quality_status = 'MISSING_LATEST' THEN 1 ELSE 0 END) AS missing_latest_count, " +
                "SUM(CASE WHEN q.quality_status = 'MIDDLE_GAP' THEN 1 ELSE 0 END) AS middle_gap_count, " +
                "SUM(CASE WHEN q.quality_status = 'INSUFFICIENT_HISTORY' THEN 1 ELSE 0 END) AS insufficient_history_count, " +
                "SUM(CASE WHEN q.quality_status IN ('PRICE_ANOMALY','VOLUME_ANOMALY','DUPLICATE_KLINE','ADJUST_ANOMALY','SYNC_FAILED','NO_TRADING_CALENDAR') THEN 1 ELSE 0 END) AS anomaly_count, " +
                "SUM(CASE WHEN q.quality_id IS NULL THEN 1 ELSE 0 END) AS unchecked_count, " +
                "MAX(q.latest_date) AS latest_quote_date, MAX(q.expected_latest_date) AS expected_trade_date " +
                "FROM t_quant_security s LEFT JOIN t_quant_data_quality q ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
                "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type IN ('STOCK','ETF','CONVERTIBLE_BOND','INDEX') " +
                "GROUP BY s.security_type";
        return jdbcTemplate.query(sql, (rs, rowNum) -> mapCurrent(rs));
    }

    private QuantMonitorOverviewVO.DataHealthType mapCurrent(ResultSet rs) throws SQLException {
        QuantMonitorOverviewVO.DataHealthType item = new QuantMonitorOverviewVO.DataHealthType();
        item.setSecurityType(StringUtils.defaultIfBlank(rs.getString("security_type"), "OTHER"));
        item.setSecurityTypeLabel(typeLabel(item.getSecurityType()));
        item.setTotalCount(rs.getInt("total_count"));
        item.setCheckedCount(rs.getInt("checked_count"));
        item.setCompleteCount(rs.getInt("complete_count"));
        item.setMissingLatestCount(rs.getInt("missing_latest_count"));
        item.setMiddleGapCount(rs.getInt("middle_gap_count"));
        item.setInsufficientHistoryCount(rs.getInt("insufficient_history_count"));
        item.setAnomalyCount(rs.getInt("anomaly_count"));
        item.setUncheckedCount(rs.getInt("unchecked_count"));
        item.setLatestQuoteDate(toLocalDate(rs.getDate("latest_quote_date")));
        item.setExpectedTradeDate(toLocalDate(rs.getDate("expected_trade_date")));
        finalizeRatio(item);
        item.setSampleProblemSymbols(sampleProblems(item.getSecurityType()));
        return item;
    }

    private String sampleProblems(String securityType) {
        String sql = "SELECT CONCAT(s.security_name, ' ', s.symbol, ' ', IFNULL(q.quality_status, 'UNCHECKED')) AS label " +
                "FROM t_quant_security s LEFT JOIN t_quant_data_quality q ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
                "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type = ? " +
                "AND (q.quality_id IS NULL OR q.quality_status <> 'COMPLETE') ORDER BY s.security_id LIMIT 5";
        try {
            List<String> labels = jdbcTemplate.queryForList(sql, String.class, securityType);
            return StringUtils.left(StringUtils.join(labels, "；"), 500);
        } catch (DataAccessException exception) {
            return "";
        }
    }

    private QuantDataHealthSnapshotEntity toEntity(LocalDate date, LocalDateTime now, QuantMonitorOverviewVO.DataHealthType item) {
        QuantDataHealthSnapshotEntity entity = new QuantDataHealthSnapshotEntity();
        entity.setSnapshotDate(date);
        entity.setSecurityType(item.getSecurityType());
        entity.setTotalCount(item.getTotalCount());
        entity.setCheckedCount(item.getCheckedCount());
        entity.setCompleteCount(item.getCompleteCount());
        entity.setMissingLatestCount(item.getMissingLatestCount());
        entity.setMiddleGapCount(item.getMiddleGapCount());
        entity.setInsufficientHistoryCount(item.getInsufficientHistoryCount());
        entity.setAnomalyCount(item.getAnomalyCount());
        entity.setUncheckedCount(item.getUncheckedCount());
        entity.setCompleteRatioPct(item.getCompleteRatioPct());
        entity.setLatestQuoteDate(item.getLatestQuoteDate());
        entity.setExpectedTradeDate(item.getExpectedTradeDate());
        entity.setSampleProblemSymbols(item.getSampleProblemSymbols());
        entity.setCheckTime(now);
        return entity;
    }

    private QuantMonitorOverviewVO.DataHealthTrend toTrend(QuantDataHealthSnapshotEntity entity) {
        QuantMonitorOverviewVO.DataHealthTrend item = new QuantMonitorOverviewVO.DataHealthTrend();
        item.setSnapshotDate(entity.getSnapshotDate());
        item.setSecurityType(entity.getSecurityType());
        item.setSecurityTypeLabel(typeLabel(entity.getSecurityType()));
        item.setTotalCount(value(entity.getTotalCount()));
        item.setCompleteCount(value(entity.getCompleteCount()));
        item.setCompleteRatioPct(defaultDecimal(entity.getCompleteRatioPct()));
        item.setMissingLatestCount(value(entity.getMissingLatestCount()));
        item.setAnomalyCount(value(entity.getAnomalyCount()));
        item.setUncheckedCount(value(entity.getUncheckedCount()));
        item.setLatestQuoteDate(entity.getLatestQuoteDate());
        item.setExpectedTradeDate(entity.getExpectedTradeDate());
        item.setSampleProblemSymbols(entity.getSampleProblemSymbols());
        item.setCheckTime(entity.getCheckTime());
        return item;
    }

    private void normalize(QuantMonitorOverviewVO.DataHealthType item) {
        item.setSecurityTypeLabel(typeLabel(item.getSecurityType()));
        finalizeRatio(item);
    }

    private void accumulate(QuantMonitorOverviewVO.DataHealthType target, QuantMonitorOverviewVO.DataHealthType source) {
        target.setTotalCount(value(target.getTotalCount()) + value(source.getTotalCount()));
        target.setCheckedCount(value(target.getCheckedCount()) + value(source.getCheckedCount()));
        target.setCompleteCount(value(target.getCompleteCount()) + value(source.getCompleteCount()));
        target.setMissingLatestCount(value(target.getMissingLatestCount()) + value(source.getMissingLatestCount()));
        target.setMiddleGapCount(value(target.getMiddleGapCount()) + value(source.getMiddleGapCount()));
        target.setInsufficientHistoryCount(value(target.getInsufficientHistoryCount()) + value(source.getInsufficientHistoryCount()));
        target.setAnomalyCount(value(target.getAnomalyCount()) + value(source.getAnomalyCount()));
        target.setUncheckedCount(value(target.getUncheckedCount()) + value(source.getUncheckedCount()));
        if (source.getLatestQuoteDate() != null && (target.getLatestQuoteDate() == null || source.getLatestQuoteDate().isAfter(target.getLatestQuoteDate()))) {
            target.setLatestQuoteDate(source.getLatestQuoteDate());
        }
        if (source.getExpectedTradeDate() != null && (target.getExpectedTradeDate() == null || source.getExpectedTradeDate().isAfter(target.getExpectedTradeDate()))) {
            target.setExpectedTradeDate(source.getExpectedTradeDate());
        }
    }

    private void finalizeRatio(QuantMonitorOverviewVO.DataHealthType item) {
        int total = value(item.getTotalCount());
        item.setCompleteRatioPct(total <= 0 ? BigDecimal.ZERO : BigDecimal.valueOf(value(item.getCompleteCount()))
                .multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP));
    }

    private String typeLabel(String type) {
        String normalized = StringUtils.defaultIfBlank(type, "OTHER").toUpperCase();
        if ("ALL".equals(normalized)) return "全部";
        if ("STOCK".equals(normalized)) return "A股";
        if ("ETF".equals(normalized)) return "ETF";
        if ("CONVERTIBLE_BOND".equals(normalized)) return "可转债";
        if ("INDEX".equals(normalized)) return "指数";
        return normalized;
    }

    private LocalDate toLocalDate(Date date) {
        return date == null ? null : date.toLocalDate();
    }

    private int value(Integer value) {
        return value == null ? 0 : value;
    }

    private BigDecimal defaultDecimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
