package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataSourceHealthRecordEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceDiagnosticVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthTrendVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface QuantDataSourceHealthRecordDao extends BaseMapper<QuantDataSourceHealthRecordEntity> {

    @Insert("INSERT INTO t_quant_data_source_health_record " +
            "(source_code, source_name, base_url, operation, bucket_time, status, request_count, success_count, failure_count, " +
            "timeout_count, total_latency_millis, max_latency_millis, last_latency_millis, last_error, note, create_time, update_time) " +
            "VALUES (#{sourceCode}, #{sourceName}, #{baseUrl}, #{operation}, #{bucketTime}, #{status}, 1, #{success}, #{failure}, " +
            "#{timeout}, #{latencyMillis}, #{latencyMillis}, #{latencyMillis}, #{error}, #{note}, NOW(), NOW()) " +
            "ON DUPLICATE KEY UPDATE source_name = VALUES(source_name), base_url = VALUES(base_url), status = VALUES(status), " +
            "request_count = request_count + 1, success_count = success_count + VALUES(success_count), " +
            "failure_count = failure_count + VALUES(failure_count), timeout_count = timeout_count + VALUES(timeout_count), " +
            "total_latency_millis = total_latency_millis + VALUES(total_latency_millis), " +
            "max_latency_millis = GREATEST(max_latency_millis, VALUES(max_latency_millis)), " +
            "last_latency_millis = VALUES(last_latency_millis), last_error = VALUES(last_error), note = VALUES(note), update_time = NOW()")
    void upsertRequest(@Param("sourceCode") String sourceCode,
                       @Param("sourceName") String sourceName,
                       @Param("baseUrl") String baseUrl,
                       @Param("operation") String operation,
                       @Param("bucketTime") LocalDateTime bucketTime,
                       @Param("status") String status,
                       @Param("success") long success,
                       @Param("failure") long failure,
                       @Param("timeout") long timeout,
                       @Param("latencyMillis") long latencyMillis,
                       @Param("error") String error,
                       @Param("note") String note);

    @Update("UPDATE t_quant_data_source_health_record SET cache_hit_count = cache_hit_count + #{hit}, " +
            "cache_miss_count = cache_miss_count + #{miss}, update_time = NOW() " +
            "WHERE source_code = #{sourceCode} AND bucket_time = #{bucketTime}")
    int increaseCache(@Param("sourceCode") String sourceCode,
                      @Param("bucketTime") LocalDateTime bucketTime,
                      @Param("hit") long hit,
                      @Param("miss") long miss);

    @Update("UPDATE t_quant_data_source_health_record SET fallback_count = fallback_count + 1, note = #{reason}, update_time = NOW() " +
            "WHERE source_code = #{sourceCode} AND bucket_time = #{bucketTime}")
    int increaseFallback(@Param("sourceCode") String sourceCode,
                         @Param("bucketTime") LocalDateTime bucketTime,
                         @Param("reason") String reason);

    @Select("SELECT source_code AS sourceCode, MAX(source_name) AS sourceName, " +
            "#{hours} AS windowHours, MIN(bucket_time) AS fromTime, MAX(bucket_time) AS toTime, " +
            "SUM(request_count) AS requestCount, SUM(success_count) AS successCount, SUM(failure_count) AS failureCount, " +
            "SUM(timeout_count) AS timeoutCount, SUM(cache_hit_count) AS cacheHitCount, SUM(cache_miss_count) AS cacheMissCount, " +
            "SUM(fallback_count) AS fallbackCount, " +
            "ROUND(IFNULL(SUM(success_count) * 100 / NULLIF(SUM(request_count), 0), 0), 2) AS availabilityPct, " +
            "ROUND(SUM(total_latency_millis) / NULLIF(SUM(request_count), 0), 0) AS avgLatencyMillis, " +
            "MAX(max_latency_millis) AS maxLatencyMillis, MAX(bucket_time) AS latestBucketTime, " +
            "SUBSTRING_INDEX(GROUP_CONCAT(status ORDER BY bucket_time DESC SEPARATOR ','), ',', 1) AS latestStatus, " +
            "SUBSTRING_INDEX(GROUP_CONCAT(last_error ORDER BY bucket_time DESC SEPARATOR '||'), '||', 1) AS lastError " +
            "FROM t_quant_data_source_health_record WHERE bucket_time >= #{fromTime} GROUP BY source_code ORDER BY source_code")
    List<QuantDataSourceHealthTrendVO> trendSummary(@Param("fromTime") LocalDateTime fromTime, @Param("hours") int hours);

    @Select("SELECT last_error AS reasonSample, SUM(failure_count) AS failureCount, " +
            "GROUP_CONCAT(DISTINCT source_code ORDER BY source_code SEPARATOR ',') AS sourceCodes, " +
            "MAX(bucket_time) AS latestTime FROM t_quant_data_source_health_record " +
            "WHERE bucket_time >= #{fromTime} AND failure_count > 0 AND last_error IS NOT NULL AND last_error <> '' " +
            "GROUP BY last_error ORDER BY failureCount DESC, latestTime DESC LIMIT #{limit}")
    List<QuantDataSourceDiagnosticVO.FailureReason> failureReasons(@Param("fromTime") LocalDateTime fromTime,
                                                                   @Param("limit") int limit);

    @Select("SELECT source_code AS sourceCode, MAX(source_name) AS sourceName, operation, " +
            "SUM(request_count) AS requestCount, SUM(failure_count) AS failureCount, " +
            "SUM(timeout_count) AS timeoutCount, " +
            "ROUND(SUM(total_latency_millis) / NULLIF(SUM(request_count), 0), 0) AS avgLatencyMillis, " +
            "MAX(max_latency_millis) AS maxLatencyMillis, MAX(bucket_time) AS latestTime " +
            "FROM t_quant_data_source_health_record WHERE bucket_time >= #{fromTime} " +
            "GROUP BY source_code, operation HAVING SUM(request_count) > 0 " +
            "ORDER BY avgLatencyMillis DESC, maxLatencyMillis DESC LIMIT #{limit}")
    List<QuantDataSourceDiagnosticVO.SlowOperation> slowOperations(@Param("fromTime") LocalDateTime fromTime,
                                                                   @Param("limit") int limit);

    @Update("DELETE FROM t_quant_data_source_health_record WHERE bucket_time < #{beforeTime}")
    int deleteBefore(@Param("beforeTime") LocalDateTime beforeTime);
}
