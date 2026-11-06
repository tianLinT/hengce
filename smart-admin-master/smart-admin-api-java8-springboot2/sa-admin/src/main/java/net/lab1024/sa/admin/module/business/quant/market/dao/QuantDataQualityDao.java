package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuantDataQualityDao extends BaseMapper<QuantDataQualityEntity> {

    @Insert("INSERT INTO t_quant_data_quality (security_id, adjust_type, actual_count, expected_count, earliest_date, latest_date, " +
            "expected_latest_date, missing_count, duplicate_count, abnormal_price_count, abnormal_volume_count, max_continuous_gap, " +
            "quality_status, problem_reason, calendar_source, check_time) VALUES (#{securityId}, #{adjustType}, #{actualCount}, " +
            "#{expectedCount}, #{earliestDate}, #{latestDate}, #{expectedLatestDate}, #{missingCount}, #{duplicateCount}, " +
            "#{abnormalPriceCount}, #{abnormalVolumeCount}, #{maxContinuousGap}, #{qualityStatus}, #{problemReason}, #{calendarSource}, #{checkTime}) " +
            "ON DUPLICATE KEY UPDATE actual_count=VALUES(actual_count), expected_count=VALUES(expected_count), earliest_date=VALUES(earliest_date), " +
            "latest_date=VALUES(latest_date), expected_latest_date=VALUES(expected_latest_date), missing_count=VALUES(missing_count), " +
            "duplicate_count=VALUES(duplicate_count), abnormal_price_count=VALUES(abnormal_price_count), abnormal_volume_count=VALUES(abnormal_volume_count), " +
            "max_continuous_gap=VALUES(max_continuous_gap), quality_status=VALUES(quality_status), problem_reason=VALUES(problem_reason), " +
            "calendar_source=VALUES(calendar_source), check_time=VALUES(check_time)")
    int upsert(QuantDataQualityEntity entity);

    /**
     * 全量质量巡检按批落库，减少每只标的一次数据库往返；失败时由服务层逐只降级。
     */
    @Insert({"<script>",
            "INSERT INTO t_quant_data_quality (security_id, adjust_type, actual_count, expected_count, earliest_date, latest_date, ",
            "expected_latest_date, missing_count, duplicate_count, abnormal_price_count, abnormal_volume_count, max_continuous_gap, ",
            "quality_status, problem_reason, calendar_source, check_time) VALUES ",
            "<foreach collection='list' item='item' separator=','>",
            "(#{item.securityId}, #{item.adjustType}, #{item.actualCount}, #{item.expectedCount}, #{item.earliestDate}, #{item.latestDate}, ",
            "#{item.expectedLatestDate}, #{item.missingCount}, #{item.duplicateCount}, #{item.abnormalPriceCount}, #{item.abnormalVolumeCount}, ",
            "#{item.maxContinuousGap}, #{item.qualityStatus}, #{item.problemReason}, #{item.calendarSource}, #{item.checkTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE actual_count=VALUES(actual_count), expected_count=VALUES(expected_count), earliest_date=VALUES(earliest_date), ",
            "latest_date=VALUES(latest_date), expected_latest_date=VALUES(expected_latest_date), missing_count=VALUES(missing_count), ",
            "duplicate_count=VALUES(duplicate_count), abnormal_price_count=VALUES(abnormal_price_count), abnormal_volume_count=VALUES(abnormal_volume_count), ",
            "max_continuous_gap=VALUES(max_continuous_gap), quality_status=VALUES(quality_status), problem_reason=VALUES(problem_reason), ",
            "calendar_source=VALUES(calendar_source), check_time=VALUES(check_time)",
            "</script>"})
    int upsertBatch(@Param("list") List<QuantDataQualityEntity> list);

    @Select("SELECT * FROM t_quant_data_quality WHERE security_id = #{securityId} AND adjust_type = #{adjustType} LIMIT 1")
    QuantDataQualityEntity selectBySecurity(@Param("securityId") Long securityId, @Param("adjustType") String adjustType);

    @Select("SELECT s.security_id FROM t_quant_security s LEFT JOIN t_quant_data_quality q " +
            "ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type IN ('STOCK','ETF') " +
            "AND (q.quality_id IS NULL OR q.quality_status <> 'COMPLETE') ORDER BY s.security_id")
    List<Long> selectIncompleteSecurityIds();

    /**
     * Load the current quality result once when preparing a retry task. The job uses the
     * status to choose a small tail refresh or a full-history repair without querying each
     * security separately.
     */
    @Select("SELECT q.* FROM t_quant_security s JOIN t_quant_data_quality q " +
            "ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type IN ('STOCK','ETF') " +
            "ORDER BY s.security_id")
    List<QuantDataQualityEntity> selectListedQualities();

    @Select("SELECT COUNT(*) FROM t_quant_security s JOIN t_quant_data_quality q " +
            "ON q.security_id = s.security_id AND q.adjust_type = 'forward' AND q.quality_status = 'COMPLETE' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type IN ('STOCK','ETF')")
    int countCompleteListedSecurities();
}
