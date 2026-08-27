package net.lab1024.sa.admin.module.business.quant.monitor.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantDataHealthSnapshotEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantDataHealthSnapshotDao extends BaseMapper<QuantDataHealthSnapshotEntity> {

    @Insert("INSERT INTO t_quant_data_health_snapshot (snapshot_date, security_type, total_count, checked_count, complete_count, " +
            "missing_latest_count, middle_gap_count, insufficient_history_count, anomaly_count, unchecked_count, complete_ratio_pct, " +
            "latest_quote_date, expected_trade_date, sample_problem_symbols, check_time) VALUES (#{snapshotDate}, #{securityType}, " +
            "#{totalCount}, #{checkedCount}, #{completeCount}, #{missingLatestCount}, #{middleGapCount}, #{insufficientHistoryCount}, " +
            "#{anomalyCount}, #{uncheckedCount}, #{completeRatioPct}, #{latestQuoteDate}, #{expectedTradeDate}, #{sampleProblemSymbols}, #{checkTime}) " +
            "ON DUPLICATE KEY UPDATE total_count=VALUES(total_count), checked_count=VALUES(checked_count), complete_count=VALUES(complete_count), " +
            "missing_latest_count=VALUES(missing_latest_count), middle_gap_count=VALUES(middle_gap_count), " +
            "insufficient_history_count=VALUES(insufficient_history_count), anomaly_count=VALUES(anomaly_count), unchecked_count=VALUES(unchecked_count), " +
            "complete_ratio_pct=VALUES(complete_ratio_pct), latest_quote_date=VALUES(latest_quote_date), expected_trade_date=VALUES(expected_trade_date), " +
            "sample_problem_symbols=VALUES(sample_problem_symbols), check_time=VALUES(check_time), update_time=NOW()")
    int upsert(QuantDataHealthSnapshotEntity entity);

    @Select("SELECT * FROM t_quant_data_health_snapshot WHERE snapshot_date >= #{fromDate} ORDER BY snapshot_date ASC, " +
            "CASE security_type WHEN 'ALL' THEN 0 WHEN 'STOCK' THEN 1 WHEN 'ETF' THEN 2 WHEN 'CONVERTIBLE_BOND' THEN 3 WHEN 'INDEX' THEN 4 ELSE 9 END")
    List<QuantDataHealthSnapshotEntity> selectSince(@Param("fromDate") LocalDate fromDate);
}
