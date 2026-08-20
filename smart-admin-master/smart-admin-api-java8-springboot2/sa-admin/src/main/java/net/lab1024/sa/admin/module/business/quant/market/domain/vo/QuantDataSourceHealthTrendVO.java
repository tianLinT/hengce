package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 最近一段时间的数据源健康趋势汇总。 */
@Data
public class QuantDataSourceHealthTrendVO {

    private String sourceCode;
    private String sourceName;
    private Integer windowHours = 24;
    private LocalDateTime fromTime;
    private LocalDateTime toTime;
    private Long requestCount = 0L;
    private Long successCount = 0L;
    private Long failureCount = 0L;
    private Long timeoutCount = 0L;
    private Long cacheHitCount = 0L;
    private Long cacheMissCount = 0L;
    private Long fallbackCount = 0L;
    private BigDecimal availabilityPct = BigDecimal.ZERO;
    private Long avgLatencyMillis;
    private Long maxLatencyMillis;
    private LocalDateTime latestBucketTime;
    private String latestStatus;
    private String lastError;
}